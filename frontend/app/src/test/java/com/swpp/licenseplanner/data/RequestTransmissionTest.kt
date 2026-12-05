package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.ui.requiresReload
import kotlinx.coroutines.runBlocking
import okhttp3.EventListener
import okhttp3.Call
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import okio.BufferedSink
import org.junit.Assert.*
import org.junit.Test
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import java.security.cert.X509Certificate

/** Real TLS sockets distinguish handshake failure from losing the reply to a transmitted mutation. */
class RequestTransmissionTest {
    private val trust = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }
    // Public test-only key material; never used by any application variant.
    private fun tls(): SSLContext {
        val store = KeyStore.getInstance("PKCS12")
        javaClass.getResourceAsStream("/localhost-retry.p12").use { store.load(it, "test-only".toCharArray()) }
        val keys = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
        keys.init(store, "test-only".toCharArray())
        return SSLContext.getInstance("TLS").apply { init(keys.keyManagers, arrayOf(trust), null) }
    }
    private fun client(starts: AtomicInteger, connects: AtomicInteger) = createApiHttpClient().newBuilder()
        .sslSocketFactory(tls().socketFactory, trust)
        .hostnameVerifier { name, _ -> name == "localhost" || name == "127.0.0.1" }
        .connectTimeout(2, TimeUnit.SECONDS).readTimeout(2, TimeUnit.SECONDS).callTimeout(3, TimeUnit.SECONDS)
        .eventListener(object : EventListener() {
            override fun secureConnectStart(call: Call) { connects.incrementAndGet() }
            override fun requestHeadersStart(call: Call) { starts.incrementAndGet() }
        }).build()
    private fun server() = MockWebServer().apply { useHttps(tls().socketFactory, false); start() }

    @Test fun handshakeResetRetriesOnceAndWritesOneShotBodyOnlyOnceForBothExecutors() = runBlocking {
        for (cancellable in listOf(false, true)) {
            val server = server()
            try {
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.FAIL_HANDSHAKE))
                server.enqueue(MockResponse().setBody("ok"))
                val starts = AtomicInteger(); val connects = AtomicInteger(); val writes = AtomicInteger()
                val body = object : RequestBody() {
                    override fun contentType(): MediaType? = null
                    override fun isOneShot() = true
                    override fun writeTo(sink: BufferedSink) { writes.incrementAndGet(); sink.writeUtf8("mutation") }
                }
                val request = Request.Builder().url(server.url("/apply")).post(body).build()
                val client = client(starts, connects)
                val result = if (cancellable) client.executeApiCancellable(request) else client.executeApi(request)
                assertEquals(HttpOutcome.Ok("ok"), result)
                assertEquals(2, connects.get())
                assertEquals(1, starts.get())
                assertEquals(1, writes.get())
            } finally { server.shutdown() }
        }
    }

    @Test fun repeatedHandshakeFailureStopsAfterOneRetryAndNeverLocks() = runBlocking {
        for (cancellable in listOf(false, true)) {
            val server = server()
            try {
                repeat(2) { server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.FAIL_HANDSHAKE)) }
                val starts = AtomicInteger(); val connects = AtomicInteger()
                val request = Request.Builder().url(server.url("/apply")).post("{}".toRequestBody()).build()
                val client = client(starts, connects)
                val result = (if (cancellable) client.executeApiCancellable(request) else client.executeApi(request)) as HttpOutcome.Failed
                assertEquals(2, connects.get())
                assertEquals(0, starts.get())
                assertTrue(result.error.definitelyNotSent())
                assertFalse(result.error.requiresReload())
            } finally { server.shutdown() }
        }
    }

    @Test fun resetAfterHeadersNeverReplaysAndRequiresReloadForBothExecutors() = runBlocking {
        for (cancellable in listOf(false, true)) {
            val server = server()
            try {
                server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                val starts = AtomicInteger(); val connects = AtomicInteger()
                val request = Request.Builder().url(server.url("/apply")).post("{}".toRequestBody()).build()
                val client = client(starts, connects)
                val result = (if (cancellable) client.executeApiCancellable(request) else client.executeApi(request)) as HttpOutcome.Failed
                assertEquals(1, connects.get())
                assertEquals(1, starts.get())
                assertFalse(result.error.definitelyNotSent())
                assertTrue(result.error.requiresReload())
                assertEquals("POST", server.takeRequest(1, TimeUnit.SECONDS)!!.method)
            } finally { server.shutdown() }
        }
    }

    @Test fun deleteUsesTheSameSafeRetryAndNeverReplaysAnUncertainDeletion() = runBlocking {
        val file = "license_planner/output/study_plan_20261016T180000000000+0900_abcdef12.csv"
        for (afterSend in listOf(false, true)) {
            val server = server()
            try {
                if (afterSend) server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AFTER_REQUEST))
                else {
                    server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.FAIL_HANDSHAKE))
                    server.enqueue(MockResponse().setResponseCode(204))
                }
                val starts = AtomicInteger(); val connects = AtomicInteger()
                val outcome = LiveAdjustmentRepository(server.url("/api/v1").toString(), client(starts, connects)).delete(file)
                assertEquals(if (afterSend) DeleteOutcome.Uncertain else DeleteOutcome.Gone, outcome)
                assertEquals(1, starts.get())
                assertEquals(if (afterSend) 1 else 2, connects.get())
            } finally { server.shutdown() }
        }
    }

    @Test fun definiteHttpRejectionIsNeverAutomaticallyRetried() = runBlocking {
        val server = server()
        try {
            server.enqueue(MockResponse().setResponseCode(429).setBody("""{"error":{"code":"RATE_LIMITED","message":"quota"}}"""))
            val starts = AtomicInteger(); val connects = AtomicInteger()
            val result = client(starts, connects).executeApi(Request.Builder().url(server.url("/apply")).post("{}".toRequestBody()).build()) as HttpOutcome.Failed
            assertEquals(ApiError.RateLimited, result.error)
            assertEquals(1, starts.get())
            assertFalse(result.error.requiresReload())
        } finally { server.shutdown() }
    }
}
