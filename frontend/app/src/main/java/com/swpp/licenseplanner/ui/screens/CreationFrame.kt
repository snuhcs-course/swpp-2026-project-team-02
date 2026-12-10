package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val CreationGreen = UiColors.Action
internal val CreationInk = UiColors.Ink
internal val CreationMuted = UiColors.Muted

/** The prototype's three creation stages; every input screen belongs to one of them. */
internal enum class CreationStage(val label: String) { Certificate("자격증 선택"), Diagnosis("진단 평가"), Schedule("시간·날짜 설정") }

/** The footer's main action, with an optional line above it and a note below. */
internal class CreationAction(
    val text: String,
    val enabled: Boolean = true,
    val busy: Boolean = false,
    val onClick: () -> Unit,
    val error: String? = null,
    val note: String? = "생성될 일정은 만든 뒤 달력에서 바로 확인할 수 있어요.",
    val secondary: Pair<String, () -> Unit>? = null,
    val secondaryEnabled: Boolean = true,
    val intent: ButtonIntent = ButtonIntent.Commit,
)

/**
 * calendar-prototype's creation page: a white toolbar with back and close, the three-stage
 * indicator, a scrolling body that starts with STEP 0N, the title and the description, and a
 * white footer with the green action.
 */
@Composable
internal fun CreationFrame(
    stage: CreationStage,
    title: String,
    description: String?,
    onBack: () -> Unit,
    onClose: (() -> Unit)? = null,
    action: CreationAction?,
    trailing: @Composable () -> Unit = {},
    scrollState: ScrollState = rememberScrollState(),
    /** The toolbar title; 자가 진단 reuses this page outside plan creation. */
    toolbarTitle: String = "학습 계획 생성하기",
    /** What the × button says to accessibility services. */
    closeLabel: String = "학습 계획 생성 닫기",
    /** Shows the three-stage indicator and STEP 0N; [eyebrow] replaces STEP 0N when it is off. */
    showStages: Boolean = true,
    eyebrow: String? = null,
    stageLabels: List<String> = CreationStage.entries.map { it.label },
    stageIndex: Int = stage.ordinal,
    /** A fixed control at the body's lower right, immediately above the action footer. */
    aboveAction: (@Composable () -> Unit)? = null,
    navigationEnabled: Boolean = true,
    helpTopic: ContextHelpTopic = when (stage) {
        CreationStage.Certificate -> ContextHelpTopic.CERTIFICATION
        CreationStage.Diagnosis -> ContextHelpTopic.DIAGNOSIS
        CreationStage.Schedule -> ContextHelpTopic.SCHEDULE_SETUP
    },
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(UiColors.Background).imePadding()) {
        Column(Modifier.background(UiColors.Background).statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().height(UiMetrics.ToolbarHeight).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(UiMetrics.IconTarget).clip(CircleShape).clickable(enabled = navigationEnabled, role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = if (!showStages) "뒤로" else if (stage == CreationStage.Certificate) "학습 계획 생성 취소" else "이전 단계" },
                    contentAlignment = Alignment.Center) { CalendarIconGlyph(CalendarIcon.Back, if (navigationEnabled) CreationInk else UiColors.DisabledInk) }
                Text(toolbarTitle, Modifier.weight(1f), fontSize = UiMetrics.ToolbarTitle, fontWeight = FontWeight.Medium, color = CreationInk,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                ContextHelpButton(helpTopic)
                trailing()
                if (onClose != null) Box(Modifier.size(UiMetrics.IconTarget).clip(CircleShape).clickable(enabled = navigationEnabled, role = Role.Button, onClick = onClose)
                    .semantics { contentDescription = closeLabel }, contentAlignment = Alignment.Center) {
                    CalendarIconGlyph(CalendarIcon.Close, if (navigationEnabled) CreationInk else UiColors.DisabledInk)
                }
            }
            if (showStages) StageIndicator(stageLabels, stageIndex)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(Modifier.fillMaxSize().verticalScroll(scrollState).padding(horizontal = UiMetrics.PageInset, vertical = 24.dp)
            .padding(bottom = if (aboveAction != null) 56.dp else 0.dp)) {
            Text(if (showStages) "STEP 0${stageIndex + 1}" else eyebrow.orEmpty(), Modifier.padding(bottom = 10.dp), fontSize = 10.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp, color = Color(0xFF42875C))
            Text(title, Modifier.padding(bottom = 10.dp).semantics { heading() }, fontSize = UiMetrics.PageTitle, fontWeight = FontWeight.SemiBold,
                letterSpacing = (-0.8).sp, lineHeight = UiMetrics.PageTitleLine, color = CreationInk)
            if (description != null) Text(description, Modifier.padding(bottom = 25.dp), fontSize = 12.sp, lineHeight = 21.sp,
                color = CreationMuted)
            content()
        }
        if (aboveAction != null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 12.dp)) { aboveAction() }
        }
        if (action != null) Column(Modifier.fillMaxWidth().background(Color.White).navigationBarsPadding()) {
            HorizontalDivider(color = Color(0xFFEEEEEE))
            Column(Modifier.padding(start = 22.dp, end = 22.dp, top = 8.dp, bottom = 20.dp)) {
                if (action.error != null) Text(action.error, Modifier.padding(vertical = 6.dp), fontSize = 12.sp, lineHeight = 18.sp,
                    color = Color(0xFFC23039))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    action.secondary?.let { (text, onClick) ->
                        CreationButton(text, Modifier.weight(1f), Color(0xFFEEEEF1), CreationInk, enabled = action.secondaryEnabled, onClick = onClick)
                    }
                    CreationButton(action.text, Modifier.weight(if (action.secondary != null) 1.4f else 1f), CreationGreen, Color.White,
                        action.enabled, action.busy, intent = action.intent, onClick = action.onClick)
                }
                if (action.note != null) Text(action.note, Modifier.fillMaxWidth().padding(top = 10.dp), fontSize = 10.sp,
                    color = Color(0xFFAAAAAA), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun StageIndicator(labels: List<String>, current: Int) {
    Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.SpaceBetween) {
        labels.forEachIndexed { index, label ->
            val reached = index <= current
            val active = index == current
            Row(Modifier.semantics(mergeDescendants = true) { if (active) stateDescription = "현재 단계" },
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(when {
                    active -> CreationGreen
                    reached -> Color.White
                    else -> Color(0xFFF0F0F2)
                }), contentAlignment = Alignment.Center) {
                    Text(if (index < current) "✓" else "${index + 1}", fontSize = 10.sp,
                        color = if (active) Color.White else if (reached) Color(0xFF2B8050) else Color(0xFFAAAAAA))
                }
                Text(label, Modifier.padding(start = 6.dp), fontSize = 10.sp,
                    color = if (reached) Color(0xFF2B8050) else Color(0xFFAAAAAA))
            }
        }
    }
}

@Composable
internal fun CreationButton(
    text: String, modifier: Modifier, fill: Color, content: Color, enabled: Boolean, busy: Boolean = false, intent: ButtonIntent? = null, accentOverride: Color? = null, onClick: () -> Unit,
) {
    val role = intent ?: if (fill == UiColors.Secondary) ButtonIntent.Dismiss else ButtonIntent.Commit
    // A local surface may tint its own action without changing downstream screen intent.
    val buttonFill = if (role == ButtonIntent.Dismiss) UiColors.Surface else accentOverride ?: UiButtonColors.background(role)
    val buttonInk = UiButtonColors.foreground(role)
    Box(modifier.heightIn(min = UiMetrics.ButtonHeight).clip(RoundedCornerShape(UiMetrics.ControlRadius))
        .background(if (enabled || busy) buttonFill else UiColors.DisabledSurface)
        .border(1.dp, if (enabled || busy) UiButtonColors.border(role) else Color.Transparent, RoundedCornerShape(UiMetrics.ControlRadius))
        .clickable(enabled = enabled && !busy, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) { CircularProgressIndicator(Modifier.size(15.dp), color = buttonInk, strokeWidth = 2.dp); Spacer(Modifier.width(8.dp)) }
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (enabled || busy) buttonInk else UiColors.DisabledInk,
                textAlign = TextAlign.Center)
        }
    }
}

/** The prototype's certificate option: a symbol tile, small overline, title, body and a ✓ or ○. */
@Composable
internal fun CreationChoice(
    selected: Boolean,
    onClick: () -> Unit,
    title: String,
    body: String? = null,
    overline: String? = null,
    symbol: String? = null,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(Modifier.padding(bottom = 10.dp).fillMaxWidth().clip(shape).background(Color.White)
        .border(if (selected) 2.dp else 1.dp, if (selected) UiColors.Action else Color(0xFFE8E8EB), shape)
        .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 13.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically) {
        if (symbol != null) {
            Box(Modifier.size(38.dp, 44.dp).clip(RoundedCornerShape(10.dp)).background(Color.White),
                contentAlignment = Alignment.Center) { Text(symbol, fontSize = 21.sp, color = Color(0xFF538066)) }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (overline != null) Text(overline, fontSize = 10.sp, color = CreationMuted)
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = CreationInk)
            if (body != null) Text(body, fontSize = 11.sp, lineHeight = 17.sp, color = CreationMuted)
        }
        Text(if (selected) "✓" else "○", Modifier.padding(start = 10.dp), fontSize = 16.sp, color = Color(0xFF408557))
    }
}

/** A white rounded section with a title and an optional grey explanation. */
@Composable
internal fun CreationSection(title: String, body: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.padding(bottom = 16.dp).fillMaxWidth().clip(RoundedCornerShape(UiMetrics.CardRadius)).background(Color.White)
        .padding(horizontal = 18.dp, vertical = 18.dp)) {
        Text(title, Modifier.padding(bottom = 9.dp).semantics { heading() }, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            color = CreationInk)
        if (body != null) Text(body, Modifier.padding(bottom = 12.dp), fontSize = 11.sp, lineHeight = 18.sp, color = Color(0xFF999999))
        content()
    }
}

/** The green summary card of the diagnosis result. */
@Composable
internal fun DiagnosisSummary(caption: String, headline: String, body: String) {
    Column(Modifier.padding(bottom = 24.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(17.dp)) {
        Text(caption, fontSize = 10.sp, color = Color(0xFF62836B))
        Text(headline, Modifier.padding(top = 9.dp), fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF355C41))
        Text(body, Modifier.padding(top = 9.dp), fontSize = 11.sp, lineHeight = 18.sp, color = Color(0xFF78887A))
    }
}

/** The small green label naming the certificate above diagnosis questions. */
@Composable
internal fun CreationCertLabel(text: String) {
    Text(text, Modifier.padding(bottom = 20.dp).clip(RoundedCornerShape(7.dp)).background(Color.White)
        .padding(horizontal = 10.dp, vertical = 7.dp), fontSize = 11.sp, color = Color(0xFF4F775A))
}

/** A tappable date row: label, the date or 날짜 선택, and a chevron. */
@Composable
internal fun CreationDateField(label: String, date: java.time.LocalDate?, onClick: () -> Unit) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(label, fontSize = 12.sp, color = Color(0xFF777777))
        Row(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(UiColors.Background)
            .border(1.dp, Color(0xFFE1E3E3), RoundedCornerShape(8.dp)).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp).semantics(mergeDescendants = true) {},
            verticalAlignment = Alignment.CenterVertically) {
            Text(date?.let { "%d.%02d.%02d (%s)".format(it.year, it.monthValue, it.dayOfMonth,
                it.dayOfWeek.getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.KOREAN)) } ?: "날짜 선택",
                Modifier.weight(1f), fontSize = 13.sp, color = if (date == null) Color(0xFFAAAAAA) else Color(0xFF333333))
            Text("›", fontSize = 16.sp, color = Color(0xFFAAAAAA))
        }
    }
}
