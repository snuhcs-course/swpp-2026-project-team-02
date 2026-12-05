package com.swpp.licenseplanner.ui.screens

/** Successes only: browsing, cancellation and unsuccessful saves never publish these events. */
internal enum class CalendarSuccess(val message: String) {
    PlanCreated("학습 계획을 만들었어요."),
    PlanUpdated("학습 계획을 변경했어요."),
    SessionAdded("학습 일정을 추가했어요."),
    SessionDeleted("학습 일정을 삭제했어요."),
    PlanDeleted("학습 계획을 삭제했어요."),
    ScheduleMoved("학습 일정을 옮겼어요."),
    ScheduleAdjusted("학습 일정을 조정했어요."),
    ProgressSaved("학습 진행률을 저장했어요."),
    ExamChanged("시험일을 변경했어요."),
    StudyReassigned("남은 학습 일정을 다시 배정했어요."),
    AssessmentSaved("자가 진단 결과를 저장했어요."),
    CalendarSynced("캘린더를 동기화했어요."),
    CalendarExported("캘린더로 내보냈어요."),
    SettingsSaved("설정을 저장했어요."),
    ConflictAdjusted(CONFLICT_ADJUSTMENT_COMPLETE),
}

internal data class CalendarCompletion(val id: Long, val success: CalendarSuccess)
