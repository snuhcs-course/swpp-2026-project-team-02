package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.ButtonIntent
import com.swpp.licenseplanner.ui.theme.UiButtonColors
import com.swpp.licenseplanner.ui.theme.UiMetrics
import com.swpp.licenseplanner.ui.theme.UiColors

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog

/** Shows only the API's comment; an absent/blank value has no generated fallback. */
@Composable
internal fun AgentCommentButton(summary: String?, enabled: Boolean = true, waiting: Boolean = false) {
    val comment = summary?.trim()?.takeIf { it.isNotEmpty() }
    val available = enabled && !waiting && comment != null
    // Also animate a ready comment on first appearance after navigating from a loading screen.
    var visualAvailable by remember { mutableStateOf(false) }
    LaunchedEffect(available) { visualAvailable = available }
    val background by animateColorAsState(if (visualAvailable) UiColors.Action else Color(0xFFF1F2F4),
        tween(300), label = "comment background")
    val foreground by animateColorAsState(if (visualAvailable) Color.White else Color(0xFFB8BCC0),
        tween(300), label = "comment icon")
    var showing by rememberSaveable(summary) { mutableStateOf(false) }
    Box(Modifier.size(44.dp).clip(CircleShape)
        .background(background)
        .clickable(enabled = available, role = Role.Button) { showing = true }
        .semantics { contentDescription = if (waiting) "AI 코멘트 받는 중" else if (comment == null) "AI 코멘트 없음" else "AI 코멘트 보기" },
        contentAlignment = Alignment.Center) {
        CalendarIconGlyph(CalendarIcon.Comment, foreground, 23.dp)
    }
    if (showing && comment != null) Dialog(onDismissRequest = { showing = false }) {
        val scroll = rememberScrollState()
        val maxBody = LocalConfiguration.current.screenHeightDp.dp * .5f
        Surface(shape = RoundedCornerShape(24.dp), color = Color.White) {
            Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("AI 코멘트", Modifier.weight(1f), fontSize = UiMetrics.DialogTitle, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.size(44.dp).clip(CircleShape).clickable { showing = false }
                        .semantics { contentDescription = "AI 코멘트 닫기" }, contentAlignment = Alignment.Center) {
                        CalendarIconGlyph(CalendarIcon.Close, Color(0xFF777777))
                    }
                }
                Box(Modifier.fillMaxWidth().heightIn(max = maxBody).drawWithContent {
                    drawContent()
                    if (scroll.maxValue > 0) {
                        val x = size.width - 2.dp.toPx()
                        val visible = size.height
                        val full = visible + scroll.maxValue
                        val thumb = (visible * visible / full).coerceAtLeast(24.dp.toPx()).coerceAtMost(visible)
                        val top = (visible - thumb) * scroll.value / scroll.maxValue
                        drawLine(Color(0xFFE4E7E5), Offset(x, 0f), Offset(x, visible), 3.dp.toPx(), StrokeCap.Round)
                        drawLine(Color(0xFF7F9486), Offset(x, top), Offset(x, top + thumb), 3.dp.toPx(), StrokeCap.Round)
                    }
                }) {
                    Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        comment.split("\n\n").forEach { paragraph ->
                            Text(paragraph, fontSize = 14.sp, lineHeight = 23.sp, color = Color(0xFF555555))
                        }
                    }
                }
                FlatButton("닫기", Modifier.fillMaxWidth(), Color(0xFF2B8A57), Color.White, enabled = true, intent = ButtonIntent.Dismiss) { showing = false }
            }
        }
    }
}
