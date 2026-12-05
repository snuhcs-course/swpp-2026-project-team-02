package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.ui.PlanStorage
import kotlinx.coroutines.delay

internal enum class PlanLoadPhase { Hidden, Loading, Complete }

internal const val CONFLICT_ADJUSTMENT_COMPLETE = "충돌 일정을 정상적으로 배정했어요."

/** Shares the load-completion check's hold and fade behavior. A new event restarts the hold. */
@Composable
internal fun rememberCalendarCompletionFeedback(event: CalendarCompletion?, enabled: Boolean,
                                               onConsumed: (Long) -> Unit): CalendarCompletion? {
    var shown by remember { mutableStateOf<CalendarCompletion?>(null) }
    val consume by rememberUpdatedState(onConsumed)
    LaunchedEffect(event, enabled) {
        shown = null
        if (event != null && enabled) {
            shown = event
            delay(1_800)
            shown = null
            consume(event.id)
        }
    }
    return shown
}

/** Only a completed load shows the check; entering an already loaded calendar does not. */
@Composable
internal fun rememberPlanLoadFeedback(storage: PlanStorage): PlanLoadPhase {
    var phase by remember { mutableStateOf(if (storage == PlanStorage.Loading) PlanLoadPhase.Loading else PlanLoadPhase.Hidden) }
    var observedLoading by remember { mutableStateOf(storage == PlanStorage.Loading) }
    LaunchedEffect(storage) {
        when {
            storage == PlanStorage.Loading -> {
                observedLoading = true
                phase = PlanLoadPhase.Loading
            }
            storage == PlanStorage.Ready && observedLoading -> {
                phase = PlanLoadPhase.Complete
                delay(1_800)
                phase = PlanLoadPhase.Hidden
                observedLoading = false
            }
            else -> {
                phase = PlanLoadPhase.Hidden
                observedLoading = false
            }
        }
    }
    return phase
}

@Composable
internal fun PlanLoadFeedback(phase: PlanLoadPhase, menuOpen: Boolean, floating: Boolean = false,
                             completionMessage: String? = null) {
    var lastVisible by remember { mutableStateOf(phase) }
    var lastMessage by remember { mutableStateOf(completionMessage) }
    if (phase != PlanLoadPhase.Hidden) SideEffect { lastVisible = phase; lastMessage = completionMessage }
    val shownPhase = if (phase == PlanLoadPhase.Hidden) lastVisible else phase
    val shownMessage = if (phase == PlanLoadPhase.Hidden) lastMessage else completionMessage
    AnimatedVisibility(phase != PlanLoadPhase.Hidden, enter = fadeIn(tween(180)), exit = fadeOut(tween(280))) {
        Surface(shape = CircleShape, color = if (floating) Color.White else Color.Transparent,
            shadowElevation = if (floating) 2.dp else 0.dp) {
            Row((if (floating) Modifier.height(40.dp).padding(horizontal = 10.dp) else Modifier.padding(end = 12.dp)).semantics(mergeDescendants = true) {
                contentDescription = if (shownPhase == PlanLoadPhase.Loading) LOADING_SAVED_PLANS else shownMessage ?: "저장된 계획 불러오기 완료"
                liveRegion = LiveRegionMode.Polite
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (floating) 0.dp else 8.dp)) {
                Crossfade(shownPhase == PlanLoadPhase.Loading, animationSpec = tween(220), label = "plan load check") { loading ->
                    if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color(0xFF2B8A57))
                    else Canvas(Modifier.size(20.dp)) {
                        val ink = Color(0xFF2B8A57)
                        drawCircle(ink.copy(alpha = 0.12f))
                        drawLine(ink, Offset(size.width * .26f, size.height * .51f), Offset(size.width * .43f, size.height * .68f),
                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                        drawLine(ink, Offset(size.width * .43f, size.height * .68f), Offset(size.width * .76f, size.height * .33f),
                            strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
                AnimatedVisibility(!menuOpen && (shownPhase == PlanLoadPhase.Loading || shownMessage != null),
                    enter = fadeIn(tween(180)) + expandHorizontally(tween(220)),
                    exit = fadeOut(tween(180)) + shrinkHorizontally(tween(220))) {
                    Text(if (shownPhase == PlanLoadPhase.Complete && shownMessage != null) shownMessage
                        else if (floating) "계획 불러오는 중" else LOADING_SAVED_PLANS,
                        modifier = if (floating) Modifier.padding(start = 7.dp) else Modifier,
                        fontSize = 12.sp, color = Color(0xFF68766D), maxLines = 2)
                }
            }
        }
    }
}
