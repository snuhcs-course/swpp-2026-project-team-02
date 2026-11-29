package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.BuildConfig
import com.swpp.licenseplanner.diagnostics.RequestTimer
import okhttp3.OkHttpClient

/**
 * Live flavor wiring: HTTP repositories against the public API base URL; no demo fallback.
 * All of them share one client that sends the installation's device credential from [DeviceTokenSource],
 * and time each dispatched call with the given [RequestTimer].
 */
object FlavorRepositories {
    init {
        check(!BuildConfig.DEMO_MODE) { "live repositories in a demo build" }
    }

    private var client: OkHttpClient? = null

    @Synchronized
    private fun client(tokens: DeviceTokenSource): OkHttpClient = client
        ?: createApiHttpClient().withDeviceCredential(BuildConfig.API_BASE_URL, tokens).also { client = it }

    fun questionRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): QuestionRepository =
        LiveQuestionRepository(BuildConfig.API_BASE_URL, client(tokens), requests = requests)
    fun planningRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): PlanningRepository =
        LivePlanningRepository(BuildConfig.API_BASE_URL, client(tokens), requests = requests)
    fun adjustmentRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): AdjustmentRepository =
        LiveAdjustmentRepository(BuildConfig.API_BASE_URL, client(tokens), requests = requests)
    fun remainingStudyRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): RemainingStudyRepository =
        LiveRemainingStudyRepository(BuildConfig.API_BASE_URL, client(tokens), requests = requests)
    fun reassessmentRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): ReassessmentRepository =
        LiveReassessmentRepository(BuildConfig.API_BASE_URL, client(tokens), requests = requests)
    fun planEditRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): PlanEditRepository =
        LivePlanEditRepository(BuildConfig.API_BASE_URL, client(tokens), requests = requests)
}
