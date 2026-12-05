package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.PlanStats
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.domain.StudyProgress
import java.time.LocalDate

internal const val QUICK_OVERVIEW_LABEL = "전체 학습 현황 그래프"

/** The combined figures of the plans shown on the calendar; the full page reads the same ones. */
internal fun quickOverviewProgress(plans: List<SessionPlan>, hidden: Set<Int>, today: LocalDate): StudyProgress? =
    shownPlans(plans, hidden).takeIf { it.isNotEmpty() }?.let { PlanStats.combined(it, today).progress }

/** How many sessions are in each state, in legend order. */
internal fun statusCounts(progress: StudyProgress): List<Pair<StudyState, Int>> =
    StudyState.entries.map { state -> state to progress.studies.count { StudyState.of(it) == state } }

/** The round button on the month view that opens and closes the quick overview sheet. */
@Composable
internal fun QuickOverviewButton(open: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = if (open) CalendarActionStyle.selectedBackground else CalendarActionStyle.background,
        shadowElevation = CalendarActionStyle.elevation,
        modifier = modifier.size(CalendarActionStyle.size).testTag("quick-overview-button").semantics {
            contentDescription = QUICK_OVERVIEW_LABEL
            stateDescription = if (open) "펼쳐짐" else "접힘"
        }) {
        Box(contentAlignment = Alignment.Center) {
            CalendarOverviewGlyph(color = if (open) CalendarActionStyle.selectedForeground else CalendarActionStyle.foreground)
        }
    }
}

/** One glyph for the calendar shortcut and sidebar entry. */
@Composable
internal fun CalendarOverviewGlyph(modifier: Modifier = Modifier, color: Color = CalendarActionStyle.foreground) {
    Canvas(modifier.size(22.dp)) {
        val unit = size.width / 24f
        val stroke = Stroke(width = 1.7f * unit, cap = StrokeCap.Round)
        drawRoundRect(color, Offset(3 * unit, 3 * unit), Size(18 * unit, 18 * unit), CornerRadius(4 * unit),
            style = stroke)
        listOf(Triple(7f, 12f, 16f), Triple(12f, 7f, 16f), Triple(17f, 10f, 16f)).forEach { (x, top, bottom) ->
            drawLine(color, Offset(x * unit, top * unit), Offset(x * unit, bottom * unit), 1.7f * unit,
                StrokeCap.Round)
        }
    }
}

/** Combined progress, the expected marker and status counts, shown in place of the day agenda. */
@Composable
internal fun QuickOverviewSheet(
    progress: StudyProgress?,
    onOpenPage: () -> Unit,
    onClose: () -> Unit,
) {
    val maxHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.6f)
    CalendarPanelSurface(Modifier.fillMaxWidth().testTag("quick-overview-sheet")
        .dragDownToDismiss(onProgress = {}, onDismiss = onClose, dismissLabel = "전체 학습 현황 닫기"),
        color = Color.White, shadowElevation = 0.dp) {
        Column(Modifier.heightIn(max = maxHeight).verticalScroll(rememberScrollState())
            .padding(start = 23.dp, end = 23.dp, top = 18.dp, bottom = 18.dp)) {
            Text("전체 학습 현황", Modifier.semantics { heading() }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (progress == null) {
                Text(NO_SHOWN_PLANS, Modifier.padding(top = 12.dp).testTag("quick-overview-empty"), fontSize = 13.sp,
                    color = NoteGray)
            } else {
                Column(Modifier.padding(top = 10.dp)) { ProgressComparison(progress, "전체 학습 진행률", compact = true) }
                Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    statusCounts(progress).forEach { (state, count) ->
                        Row(Modifier.weight(1f).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(state.color))
                            Text(state.label, Modifier.padding(start = 4.dp).weight(1f, fill = false), fontSize = 10.sp,
                                color = Color(0xFF777777), maxLines = 1)
                            Text("$count", Modifier.padding(start = 3.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Text("전체 학습 현황 열기", Modifier.clip(RoundedCornerShape(10.dp)).background(Color.White)
                    .clickable(role = Role.Button, onClick = onOpenPage).padding(horizontal = 14.dp, vertical = 12.dp)
                    .testTag("quick-overview-open"), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = CalendarActionStyle.foreground)
            }
        }
    }
}
