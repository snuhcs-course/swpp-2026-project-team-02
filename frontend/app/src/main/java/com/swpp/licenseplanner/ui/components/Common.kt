package com.swpp.licenseplanner.ui.components

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.swpp.licenseplanner.R
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.swpp.licenseplanner.ui.theme.ControlBorder
import com.swpp.licenseplanner.ui.theme.Divider
import com.swpp.licenseplanner.ui.theme.Ink
import com.swpp.licenseplanner.ui.theme.InkBody
import com.swpp.licenseplanner.ui.theme.InkMuted
import com.swpp.licenseplanner.ui.theme.InkSecondary
import com.swpp.licenseplanner.ui.theme.MonoStyles
import com.swpp.licenseplanner.ui.theme.MutedSurface
import com.swpp.licenseplanner.ui.theme.OnInkSecondary
import com.swpp.licenseplanner.ui.theme.Outline
import com.swpp.licenseplanner.ui.theme.Paper

/** Leading top-bar action from the Figma frames: back arrow or close. */
enum class NavIcon(@param:DrawableRes val drawable: Int, val description: String) {
    Back(R.drawable.ic_back, "뒤로"),
    Close(R.drawable.ic_close, "닫기"),
}

/**
 * Screen frame shared by every step: top bar with the demo badge,
 * scrollable content padded 20dp, and an optional footer above a divider.
 */
@Composable
fun AppScreen(
    title: String,
    navIcon: NavIcon? = NavIcon.Back,
    onNav: () -> Unit = {},
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    scrollable: Boolean = true,
    scrollState: ScrollState = rememberScrollState(),
    trailing: @Composable RowScope.() -> Unit = {},
    aboveAction: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Scaffold(
        containerColor = ScreenBackground,
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = { TopBar(title, navIcon, onNav, trailing) },
        bottomBar = { if (footer != null) Footer(footer) },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
        val base = Modifier.fillMaxSize()
        Column(
            modifier = (if (scrollable) base.verticalScroll(scrollState) else base)
                .padding(start = 18.dp, end = 18.dp, top = 8.dp, bottom = if (aboveAction != null) 80.dp else 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
        if (aboveAction != null) Box(Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 12.dp)) { aboveAction() }
        }
    }
}

@Composable
fun TopBar(title: String, navIcon: NavIcon?, onNav: () -> Unit, trailing: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(ScreenBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
            .height(UiMetrics.ToolbarHeight)
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (navIcon == null) Spacer(Modifier.width(8.dp))
        if (navIcon == NavIcon.Back) GlyphButton(navIcon.description, onNav) {
            com.swpp.licenseplanner.ui.screens.CalendarIconGlyph(com.swpp.licenseplanner.ui.screens.CalendarIcon.Back)
        }
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Medium, color = BrandInk, maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 2.dp))
        DemoBadge()
        trailing()
        if (navIcon == NavIcon.Close) GlyphButton(navIcon.description, onNav) {
            com.swpp.licenseplanner.ui.screens.CalendarIconGlyph(com.swpp.licenseplanner.ui.screens.CalendarIcon.Close, BrandInk)
        }
    }
}

/** A 44dp round touch target around a calendar-prototype glyph. */
@Composable
private fun GlyphButton(description: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        Modifier.size(UiMetrics.IconTarget).clip(RoundedCornerShape(50)).clickable(role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun Footer(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Paper)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
            .drawBehind { drawLine(Color(0xFFEEEEEE), androidx.compose.ui.geometry.Offset(0f, 0f), androidx.compose.ui.geometry.Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(start = 22.dp, end = 22.dp, top = 12.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun IconButton44(@DrawableRes icon: Int, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        modifier = Modifier
            .size(UiMetrics.IconTarget)
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painterResource(icon),
            contentDescription = description,
            alpha = if (enabled) 1f else 0.3f,
        )
    }
}

/** Heading block in calendar-prototype's detail style: a bold title and a grey line under it. */
@Composable
fun Heading(title: String, subtitle: String? = null) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(title, fontSize = UiMetrics.PageTitle, lineHeight = UiMetrics.PageTitleLine, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.7).sp, color = BrandInk)
        if (subtitle != null) Text(subtitle, fontSize = 13.sp, lineHeight = 21.sp, color = Color(0xFF888888))
    }
}

/** The prototype's green 12-radius button, with an optional second line. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, subtitle: String? = null, intent: ButtonIntent = ButtonIntent.Commit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(UiMetrics.ControlRadius),
        color = if (enabled) UiButtonColors.background(intent) else UiColors.DisabledSurface,
        contentColor = if (enabled) UiButtonColors.foreground(intent) else UiColors.DisabledInk,
        border = BorderStroke(1.dp, if (enabled) UiButtonColors.border(intent) else Color.Transparent),
        modifier = Modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            if (subtitle != null) Text(subtitle, fontSize = 11.sp, color = if (enabled) Color(0xCCFFFFFF) else UiColors.DisabledInk)
        }
    }
}

/**
 * The prototype's soft grey button. A non-null [selected] makes it a single-choice option that is
 * tinted green when selected (used for “모르겠음”); null keeps button semantics.
 */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, enabled: Boolean = true, selected: Boolean? = null) {
    val filled = selected == true
    OptionSurface(
        choice = selected?.let { SingleChoice(text, it) },
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(UiMetrics.ControlRadius),
        color = if (!enabled) UiColors.DisabledSurface else if (filled) UiColors.Action else Color.White,
        contentColor = if (!enabled) UiColors.DisabledInk else if (filled) Color.White else BrandInk,
        border = BorderStroke(1.5.dp, if (!enabled) Color.Transparent else if (filled) UiColors.Action else Color(0xFFD0D2D6)),
        modifier = Modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight),
    ) {
        Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
            Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        }
    }
}

/** Accessible label and state of one option in a single-choice group. */
class SingleChoice(val label: String, val selected: Boolean)

/**
 * Clickable [Surface], or with a [choice] a radio option. The option is one leaf
 * accessibility node holding its label, role and selection state: Compose reports the
 * RadioButton class only for nodes without semantic children, so the content's own
 * semantics (text, decorative indicator) are cleared.
 */
@Composable
private fun OptionSurface(
    choice: SingleChoice?,
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean = true,
    shape: Shape,
    color: Color,
    contentColor: Color = contentColorFor(color),
    border: BorderStroke,
    content: @Composable () -> Unit,
) {
    if (choice == null) {
        Surface(onClick, modifier, enabled, shape, color, contentColor, border = border, content = content)
    } else {
        Surface(
            modifier = modifier
                .clip(shape)
                .selectable(selected = choice.selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
                .clearAndSetSemantics { text = AnnotatedString(choice.label) },
            shape = shape,
            color = color,
            contentColor = contentColor,
            border = border,
            content = content,
        )
    }
}

/** Soft information card; notices can opt into a meaningful [borderColor] and [background]. */
@Composable
fun OutlinedCard(
    modifier: Modifier = Modifier,
    borderColor: Color = Color.Transparent,
    borderWidth: Dp = 1.dp,
    background: Color = Paper,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(UiMetrics.CardRadius))
            .background(background)
            .border(borderWidth, borderColor, RoundedCornerShape(UiMetrics.CardRadius))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/**
 * Selectable option card; the selected card keeps a white surface with a 2dp accent border and a filled indicator.
 * A non-null [choiceLabel] exposes it as a labeled radio option (assessment answers).
 * A disabled card turns to the muted fill and keeps showing its selection but ignores taps.
 */
@Composable
fun ChoiceCard(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    choiceLabel: String? = null,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    OptionSurface(
        choice = choiceLabel?.let { SingleChoice(it, selected) },
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        color = if (!enabled) Color(0xFFF4F4F6) else Paper,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) UiColors.Action else Color(0xFFE8E8EB)),
        modifier = modifier.fillMaxWidth().heightIn(min = 52.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AnswerIndicator(selected)
            content()
        }
    }
}

/** A radio ring that fills green when selected. */
@Composable
fun AnswerIndicator(selected: Boolean) {
    Box(Modifier.size(18.dp).clip(RoundedCornerShape(50)).border(1.5.dp, if (selected) BrandGreen else Color(0xFFBBBBBB), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center) {
        if (selected) Box(Modifier.size(9.dp).clip(RoundedCornerShape(50)).background(BrandGreen))
    }
}

/** Label on the left, SemiBold value on the right. */
@Composable
fun InfoRow(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        Text(label, fontSize = 13.sp, lineHeight = 20.sp, color = Color(0xFF777777))
        Text(value, fontSize = 13.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF333333),
            textAlign = TextAlign.End, modifier = Modifier.weight(1f))
    }
}

/** 8dp rounded track with a green fill (question progress and score bars). */
@Composable
fun ProgressTrack(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFFE6EBE7))) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(RoundedCornerShape(4.dp)).background(BrandGreen))
    }
}

/** Small soft tag, e.g. “AI” or “기존 일정”. */
@Composable
fun Tag(text: String, mono: Boolean = false) {
    Text(
        text,
        style = if (mono) MonoStyles.tag else MaterialTheme.typography.labelSmall.copy(fontSize = MonoStyles.tag.fontSize,
            fontWeight = FontWeight.Medium),
        color = Color(0xFF4F775A),
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Color.White).padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

/** Dashed “AI output” box from the Figma frames (1.5dp #5A5A5A, 8dp corners). */
@Composable
fun DashedBox(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .drawBehind {
                val stroke = 1.5.dp.toPx()
                drawRoundRect(
                    color = InkMuted,
                    topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                    size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                    cornerRadius = CornerRadius(8.dp.toPx()),
                    style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))),
                )
            }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

/** Soft green summary box. */
@Composable
fun MutedBox(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Note(text: String, modifier: Modifier = Modifier) {
    Text(text, fontSize = 12.sp, lineHeight = 19.sp, color = Color(0xFF888888), modifier = modifier)
}

@Composable
fun FieldLabel(text: String) {
    Text(text, fontSize = 12.sp, color = Color(0xFF777777))
}

/** Centered spinner and message for loading states. */
@Composable
fun LoadingBlock(message: String, detail: String? = null) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(color = BrandGreen, trackColor = Color(0xFFE5F1E9), strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
        Text(message, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = BrandInk, textAlign = TextAlign.Center)
        if (detail != null) Note(detail)
    }
}

/** The prototype's soft red notice with the alert glyph. */
@Composable
fun AlertCard(title: String, body: String, filled: Boolean = false) {
    val background = if (filled) UiColors.Error else Color.White
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(background)
        .border(1.dp, if (filled) background else Color(0xFFF3D5D7), RoundedCornerShape(14.dp)).padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        com.swpp.licenseplanner.ui.screens.CalendarIconGlyph(com.swpp.licenseplanner.ui.screens.CalendarIcon.Alert,
            if (filled) Color.White else Color(0xFFCF3E49), 20.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (filled) Color.White else Color(0xFFAA2932))
            Text(body, fontSize = 12.sp, lineHeight = 19.sp, color = if (filled) Color.White else Color(0xFF8E3A41))
        }
    }
}

/**
 * Bordered input-like box (Figma date field: #8A8A8A 1.5dp, 8dp corners, 48dp).
 * [highlighted] marks the field an error message refers to with a 2dp Ink border.
 */
@Composable
fun InputBox(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, highlighted: Boolean = false, enabled: Boolean = true) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = Color(0xFFFAFAFA),
        border = if (highlighted) BorderStroke(2.dp, Color(0xFFC23039)) else BorderStroke(1.dp, Color(0xFFE1E3E3)),
        modifier = modifier.fillMaxWidth().heightIn(min = UiMetrics.ButtonHeight),
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
            Text(text, style = MaterialTheme.typography.bodyLarge, color = Ink)
        }
    }
}

internal val ScreenBackground = UiColors.Background
internal val BrandGreen = UiColors.Action
internal val BrandInk = UiColors.Ink

/** Neutral exit action shared by dialogs: closing never looks like saving. */
@Composable
fun DialogDismissButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                        content: @Composable RowScope.() -> Unit) {
    androidx.compose.material3.OutlinedButton(onClick = onClick, modifier = modifier, enabled = enabled,
        shape = RoundedCornerShape(UiMetrics.ControlRadius),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = Color.White, contentColor = UiColors.Ink,
            disabledContainerColor = UiColors.DisabledSurface, disabledContentColor = UiColors.DisabledInk),
        border = BorderStroke(1.dp, if (enabled) Color(0xFFD0D2D6) else UiColors.DisabledSurface), content = content)
}
