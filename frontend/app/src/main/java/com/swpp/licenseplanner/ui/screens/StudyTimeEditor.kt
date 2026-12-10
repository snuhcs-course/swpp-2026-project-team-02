package com.swpp.licenseplanner.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.swpp.licenseplanner.domain.*
import com.swpp.licenseplanner.ui.CalendarReadState
import com.swpp.licenseplanner.ui.StudyTimeImpact
import com.swpp.licenseplanner.ui.theme.ButtonIntent
import java.time.LocalDate
import java.time.LocalTime

/** What the study-time editor says about the times drawn so far. */
internal fun studyTimeImpactText(impact: StudyTimeImpact): String = when (impact) {
    StudyTimeImpact.Unchanged -> "지금 공부 시간과 같아요."
    is StudyTimeImpact.Invalid -> impact.message
    is StudyTimeImpact.Ready ->
        if (impact.sources.isNotEmpty()) "새 시간에 맞지 않는 일정 ${impact.sources.size}개를 다시 배치해요."
        else "옮길 일정이 없어요. 공부 시간만 저장해요."
}

/** Said when future weeks keep their own study times. */
internal fun studyTimeOverrideNotice(overrides: Map<LocalDate, WeekWindows>, today: LocalDate): String? {
    val kept = overrides.keys.count { !it.plusDays(6).isBefore(today) }
    return if (kept == 0) null else "따로 공부 시간을 정한 주 ${kept}개는 그 시간을 그대로 써요. 여기서 바꾸는 시간은 나머지 주에 적용돼요."
}

/** A local draft: palette, week navigation, minute edits and undo never touch the saved plan. */
internal class StudyTimeEditorState(initial: StudyAvailability, start: LocalDate, exam: LocalDate, today: LocalDate) {
    var form by mutableStateOf(PlanFormState(preparationStart = start, examDate = exam,
        availability = initial.base.toEditorDays(), availabilityOverrides = initial.overrides.mapValues { it.value.toEditorDays() }))
        private set
    var week by mutableStateOf(form.studyWeeks.firstOrNull { it >= StudyAvailability.mondayOf(today) } ?: form.studyWeeks.lastOrNull())
        private set

    fun showWeek(value: LocalDate) { if (value in form.studyWeeks) week = value }
    fun paint(value: LocalDate, brush: AvailabilityBrush, cells: Map<Weekday, Set<Int>>, add: Boolean) {
        if (value in form.studyWeeks) form = paintAvailability(form, value, brush, cells, add)
    }
    fun restore(value: AvailabilityPaintState) { form = value.restore(form) }
    fun replace(value: LocalDate, days: Map<Weekday, DayAvailability>?) {
        if (value in form.studyWeeks) form = form.copy(
            availabilityOverrides = if (days == null) form.availabilityOverrides - value else form.availabilityOverrides + (value to days),
            availabilityRest = form.availabilityRest - value)
    }
    fun capture(day: Weekday, index: Int?, scope: LocalDate?): AvailabilityWindowTarget? {
        val days = if (scope == null) form.availability else form.availabilityOverrides[scope] ?: return null
        val windows = days[day]?.windows().orEmpty()
        return if (index != null && index !in windows.indices) null else AvailabilityWindowTarget(day, scope, windows, index, form.shownWeek(week))
    }
    fun setDays(scope: LocalDate?, windows: Map<Weekday, List<WindowSpec>>) {
        if (windows.values.flatten().any { !WindowSpec.isValidDuration(it.durationMinutes) }) return
        val edited = windows.mapValues { DayAvailability.of(it.value) }
        if (scope == null) form = form.copy(availability = form.availability + edited)
        else if (scope in form.studyWeeks) form = form.copy(availabilityOverrides = form.availabilityOverrides +
            (scope to ((form.availabilityOverrides[scope] ?: form.availability) + edited)))
    }
    fun apply(target: AvailabilityWindowTarget, start: LocalTime, minutes: Int, days: Set<Weekday>): List<Weekday>? {
        if (capture(target.day, target.index, target.week) != target || !WindowSpec.isValidDuration(minutes) ||
            start.second != 0 || start.nano != 0 || (target.index != null && (days - target.day).isNotEmpty())) return null
        val window = WindowSpec(start, minutes)
        val chosen = days + target.day
        if (target.index == null) {
            val conflicts = form.studyAvailability.additionConflicts(window, chosen, target.week)
            if (conflicts.isNotEmpty()) return conflicts.toList()
        }
        val current = target.week?.let { form.availabilityOverrides[it] } ?: form.availability
        setDays(target.week, chosen.associateWith { day ->
            val original = current[day]?.windows().orEmpty()
            if (target.index == null) original + window else original.toMutableList().apply { this[target.index] = window }
        })
        return emptyList()
    }
    fun remove(target: AvailabilityWindowTarget): Boolean {
        val index = target.index ?: return false
        if (capture(target.day, index, target.week) != target) return false
        setDays(target.week, mapOf(target.day to target.windows.filterIndexed { i, _ -> i != index }))
        return true
    }
}

/** Saved-plan variant of the creation calendar; submit still uses affected-session preview/apply. */
@Composable
internal fun StudyTimeEditor(
    initial: WeekWindows,
    overrides: Map<LocalDate, WeekWindows>,
    today: LocalDate,
    impact: (StudyAvailability) -> StudyTimeImpact,
    busy: Boolean,
    onCancel: () -> Unit,
    onConfirm: (StudyAvailability) -> Unit,
    preparationStart: LocalDate = today,
    examDate: LocalDate = today.plusDays(14),
    existingBusy: List<AvailabilityBusy> = emptyList(),
) {
    val state = remember(initial, overrides, preparationStart, examDate) {
        StudyTimeEditorState(StudyAvailability(initial, overrides), preparationStart, examDate, today)
    }
    val availability = state.form.studyAvailability
    val verdict = impact(availability)
    val ready = verdict as? StudyTimeImpact.Ready
    val direct = ready?.sources?.isEmpty() == true
    Dialog(onDismissRequest = { if (!busy) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.let { window ->
                WindowCompat.getInsetsController(window, view).apply {
                    isAppearanceLightStatusBars = true
                    isAppearanceLightNavigationBars = true
                }
            }
        }
        BackHandler { if (!busy) onCancel() }
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            AvailabilityScreen(form = state.form, selectedWeek = state.week, generating = busy, plansSaved = true,
                calendarRead = CalendarReadState.Idle,
                actions = AvailabilityActions(
                    onCapture = state::capture, onApply = state::apply, onRemove = state::remove,
                    onShowWeek = state::showWeek,
                    onReplaceWeek = { state.replace(it, state.form.availability) },
                    onClearWeek = { state.replace(it, emptyWeek()) },
                    onResetWeek = { state.replace(it, null) },
                    onSetDays = state::setDays, onPaint = state::paint, onRestorePainting = state::restore,
                ), onBack = onCancel, onClose = null,
                onGenerate = { if (!busy && ready != null) onConfirm(ready.availability) },
                onReadCalendar = {}, onOpenCalendarSettings = {}, existingBusy = existingBusy,
                editor = AvailabilityEditorOptions("공부 시간 바꾸기", if (direct) "저장하기" else "변경 예정 보기",
                    ready != null, studyTimeImpactText(verdict), if (direct) ButtonIntent.Commit else ButtonIntent.Preview))
        }
    }
}
