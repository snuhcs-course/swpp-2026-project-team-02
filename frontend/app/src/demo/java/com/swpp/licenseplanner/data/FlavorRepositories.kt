package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.BuildConfig
import com.swpp.licenseplanner.diagnostics.RequestTimer

/**
 * Demo flavor wiring: local questions, the labeled demo planner and demo adjuster.
 * The device credential is never read and nothing is timed: demo makes no API request.
 */
@Suppress("UNUSED_PARAMETER")
object FlavorRepositories {
    init {
        check(BuildConfig.DEMO_MODE) { "demo repositories in a non-demo build" }
    }

    fun questionRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): QuestionRepository = DemoQuestionRepository()
    fun planningRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): PlanningRepository = DemoPlanningRepository()
    fun adjustmentRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): AdjustmentRepository = DemoAdjustmentRepository()
    fun remainingStudyRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): RemainingStudyRepository =
        DemoRemainingStudyRepository()
    fun reassessmentRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): ReassessmentRepository =
        DemoReassessmentRepository(DemoReassessmentFixture.byCertification)
    fun planEditRepository(tokens: DeviceTokenSource, requests: RequestTimer = RequestTimer.Off): PlanEditRepository =
        UnavailablePlanEdit
}
