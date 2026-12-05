package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.ApiErrorEnvelope
import com.swpp.licenseplanner.diagnostics.ApiOperation
import com.swpp.licenseplanner.diagnostics.RequestOutcome
import com.swpp.licenseplanner.diagnostics.RequestSource
import com.swpp.licenseplanner.diagnostics.RequestTimer
import com.swpp.licenseplanner.diagnostics.TaskSource
import com.swpp.licenseplanner.diagnostics.TimedRequest
import com.swpp.licenseplanner.domain.ManualMoveRejection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.resumeWithException
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import kotlin.coroutines.resume
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

/**
 * OkHttp client with timeouts of 10 s connect, 120 s read and whole call (Gemini latency).
 *
 * HTTP/1.1 only: every exchange asks for `Connection: close` (see [executeApi]), which HTTP/2
 * ignores. Over HTTPS the school gateway would otherwise negotiate HTTP/2, OkHttp would reuse
 * one pooled connection after the gateway dropped it, and calls that may not retry (adjustments)
 * failed with "Connection reset".
 */
fun createApiHttpClient(): OkHttpClient = OkHttpClient.Builder()
    .protocols(listOf(Protocol.HTTP_1_1))
    .connectTimeout(10, TimeUnit.SECONDS)
    .readTimeout(120, TimeUnit.SECONDS)
    .callTimeout(120, TimeUnit.SECONDS)
    .build()

/** Joins the configured base URL and an API path without doubling slashes. */
fun apiUrl(baseUrl: String, path: String): String = baseUrl.trimEnd('/') + path

/** Result of one HTTP exchange before body interpretation. */
internal sealed interface HttpOutcome {
    data class Ok(val body: String) : HttpOutcome
    data class Failed(val error: ApiError, val routeNotFound: Boolean = false) : HttpOutcome
}

/**
 * Executes [request] off the main thread and maps non-2xx statuses and I/O errors.
 * [planErrors] enables the stored-plan codes, which only the adjustment route returns.
 * With an [operation], [timer] times the exchange from dispatch until the whole response body
 * is read or the call fails; interpreting the body is not included.
 *
 * Every exchange asks for `Connection: close`: the API server closes the socket after each
 * response without saying so, and a pooled connection reused shortly afterwards fails on send,
 * which a one-shot adjustment body cannot recover from.
 */
internal suspend fun OkHttpClient.executeApi(
    request: Request,
    io: CoroutineDispatcher = Dispatchers.IO,
    planErrors: Boolean = false,
    operation: ApiOperation? = null,
    timer: RequestTimer = RequestTimer.Off,
): HttpOutcome = executeWithSafeRetry(request, io, operation, timer,
    onResponse = { response -> response.outcome(planErrors) },
    onFailure = { HttpOutcome.Failed(it) })

/** Shares the bounded retry policy, while also cancelling the underlying asynchronous call. */
internal suspend fun OkHttpClient.executeApiCancellable(
    request: Request,
    io: CoroutineDispatcher = Dispatchers.IO,
    planErrors: Boolean = false,
    operation: ApiOperation? = null,
    timer: RequestTimer = RequestTimer.Off,
): HttpOutcome = executeWithSafeRetry(request, io, operation, timer,
    onResponse = { response -> response.outcome(planErrors) },
    onFailure = { HttpOutcome.Failed(it) }, cancellable = true)

/** One logical request, at most two calls. Only a provably pre-header transport failure may retry. */
internal suspend fun <T> OkHttpClient.executeWithSafeRetry(
    request: Request,
    io: CoroutineDispatcher,
    operation: ApiOperation?,
    timer: RequestTimer,
    onResponse: (Response) -> T,
    onFailure: (ApiError) -> T,
    cancellable: Boolean = false,
): T = withContext(io) {
    val timed = timer.begin(operation, currentCoroutineContext()[RequestSource]?.source)
    try {
        for (attempt in 0..1) {
            currentCoroutineContext().ensureActive()
            val tracker = RequestSendTracker()
            val trackedClient = newBuilder().retryOnConnectionFailure(false)
                .eventListenerFactory { call -> tracker.listener(eventListenerFactory.create(call)) }.build()
            try {
                val call = trackedClient.newCall(request.newBuilder().header("Connection", "close").build())
                val (value, status) = if (cancellable) call.awaitMappedResponse(onResponse)
                    else call.execute().use { onResponse(it) to it.code }
                timed.end(requestOutcomeFor(status))
                return@withContext value
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                currentCoroutineContext().ensureActive()
                val started = tracker.started.get()
                if (attempt == 0 && !started && error is IOException &&
                    error !is DeviceTokenUnavailableException && error !is CrossOriginRequestException) {
                    delay(200)
                    continue
                }
                timed.end(requestOutcomeFor(error))
                return@withContext onFailure(classifyTransportError(error, started))
            }
        }
        error("unreachable request attempt")
    } catch (cancelled: CancellationException) {
        timed.end(RequestOutcome.Cancelled)
        throw cancelled
    }
}

/** Consume/close the body before resuming; cancellation remains connected while the body is read. */
private suspend fun <T> Call.awaitMappedResponse(map: (Response) -> T): Pair<T, Int> = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }
        override fun onResponse(call: Call, response: Response) {
            try {
                val value = response.use { map(it) to it.code }
                if (continuation.isActive) continuation.resume(value)
            } catch (error: Exception) {
                if (continuation.isActive) continuation.resumeWithException(error)
            }
        }
    })
}

/**
 * Stops OkHttp from replaying a mutation by itself (408/503 `Retry-After: 0` follow-ups, redirects,
 * recovery after sending); only an explicit retry may send it again.
 */
internal class OneShotBody(private val delegate: RequestBody) : RequestBody() {
    override fun contentType() = delegate.contentType()
    override fun contentLength() = delegate.contentLength()
    override fun writeTo(sink: BufferedSink) = delegate.writeTo(sink)
    override fun isOneShot() = true
}

/** Starts timing [operation]; a failing timer never affects the call. */
internal fun RequestTimer.begin(operation: ApiOperation?, source: TaskSource? = null): TimedRequest? =
    operation?.let { runCatching { startRequest(it, source) }.getOrNull() }

/** Finishes this timing, if any; a failing timer never affects the call. */
internal fun TimedRequest?.end(outcome: RequestOutcome) {
    if (this != null) runCatching { finish(outcome) }
}

/** The timed outcome of a response with [status]. */
internal fun requestOutcomeFor(status: Int): RequestOutcome = when (status) {
    in 200..299 -> RequestOutcome.Success
    408, 504 -> RequestOutcome.Timeout
    in 400..499 -> RequestOutcome.Rejected
    else -> RequestOutcome.Failure
}

/** The timed outcome of a call that ended with [error] instead of a response. */
internal fun requestOutcomeFor(error: Exception): RequestOutcome =
    if (error is InterruptedIOException) RequestOutcome.Timeout else RequestOutcome.Failure

private fun Response.outcome(planErrors: Boolean): HttpOutcome {
    val body = body.string()
    return if (isSuccessful) HttpOutcome.Ok(body)
    else failureForStatus(code, body, planErrors)
}

internal fun errorForStatus(status: Int, body: String, planErrors: Boolean = false): ApiError =
    failureForStatus(status, body, planErrors).error

private fun failureForStatus(status: Int, body: String, planErrors: Boolean): HttpOutcome.Failed {
    val error = try {
        ApiJson.decodeFromString(ApiErrorEnvelope.serializer(), body).error
    } catch (_: Exception) {
        null // Lenient: fall back to a generic message.
    }
    val message = error?.message?.takeIf { it.isNotBlank() }
    // Only the exact status/code pairs; anything else keeps its generic category.
    val mapped = when {
        status == 401 && error?.code == INVALID_DEVICE_TOKEN -> ApiError.DeviceTokenRejected
        status == 429 && error?.code == RATE_LIMITED -> ApiError.RateLimited
        planErrors && status == 404 && error?.code == PLAN_NOT_FOUND -> ApiError.PlanNotFound
        planErrors && status == 409 && error?.code == PLAN_CONFLICT -> ApiError.PlanConflict
        planErrors && status == 422 && error?.code == REASSESSMENT_PREVIEW_EXPIRED -> ApiError.ReassessmentPreviewExpired
        planErrors && status == 422 && ManualMoveRejection.ofCode(error?.code) != null ->
            ApiError.ManualMoveRejected(ManualMoveRejection.ofCode(error?.code)!!)
        else -> genericError(status, message, body)
    }
    return HttpOutcome.Failed(mapped, status == 404 && error?.code == "NOT_FOUND" && message == "API route not found")
}

private const val PLAN_NOT_FOUND = "PLAN_NOT_FOUND"
private const val PLAN_CONFLICT = "PLAN_CONFLICT"
private const val REASSESSMENT_PREVIEW_EXPIRED = "REASSESSMENT_PREVIEW_EXPIRED"
private const val INVALID_DEVICE_TOKEN = "INVALID_DEVICE_TOKEN"
private const val RATE_LIMITED = "RATE_LIMITED"

private fun genericError(status: Int, message: String?, body: String): ApiError =
    when (status) {
        408, 504 -> ApiError.RequestTimeout("HTTP $status\n${responseDiagnostic(message, body)}")
        422 -> ApiError.InvalidInput(message ?: responseDiagnostic(message, body))
        404 -> ApiError.Configuration
        503 -> ApiError.ServerUnavailable(message, responseDiagnostic(message, body))
        in 500..599 -> ApiError.ServerFailure(status, responseDiagnostic(message, body))
        else -> ApiError.UnknownFailure(status, responseDiagnostic(message, body))
    }

private fun classifyTransportError(error: Exception, requestSent: Boolean): ApiError {
    if (error is DeviceTokenUnavailableException) return ApiError.DeviceTokenUnavailable
    // Fixed text: the blocked origin and any credential stay out of diagnostics.
    if (error is CrossOriginRequestException) return ApiError.UnknownFailure(rawDiagnostic = CROSS_ORIGIN_DIAGNOSTIC)
    val diagnostic = "${error.javaClass.name}: ${error.message.orEmpty()}".take(MAX_DIAGNOSTIC_LENGTH)
    return when (error) {
        is SocketTimeoutException -> ApiError.RequestTimeout(diagnostic, requestSent = requestSent)
        is UnknownHostException, is NoRouteToHostException -> ApiError.NetworkUnavailable(diagnostic, requestSent = requestSent)
        is ConnectException -> ApiError.ServerUnreachable(diagnostic, requestSent = requestSent)
        is IOException -> ApiError.UnknownFailure(rawDiagnostic = diagnostic, requestSent = requestSent)
        else -> ApiError.UnknownFailure(rawDiagnostic = diagnostic)
    }
}

private fun responseDiagnostic(message: String?, body: String): String =
    (message?.takeIf { it.isNotBlank() } ?: body.trim().ifBlank { "No response body" })
        .take(MAX_DIAGNOSTIC_LENGTH)

private const val MAX_DIAGNOSTIC_LENGTH = 4_000
private const val CROSS_ORIGIN_DIAGNOSTIC = "A redirect or request to another origin was blocked."
