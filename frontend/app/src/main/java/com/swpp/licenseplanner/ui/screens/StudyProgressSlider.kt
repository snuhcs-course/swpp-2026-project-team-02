package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** One-percent steps with a quiet, tick-free track instead of one hundred visual tick marks. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StudyProgressSlider(value: Float, onValueChange: (Float) -> Unit, onValueChangeFinished: () -> Unit,
    enabled: Boolean, saving: Boolean, modifier: Modifier = Modifier, accent: Color = Color(0xFF2B8A57)) {
    val active = if (enabled || saving) accent else Color(0xFFBDBDBD)
    Slider(value = value, onValueChange = { onValueChange(it.roundToInt().toFloat()) },
        onValueChangeFinished = onValueChangeFinished, enabled = enabled, valueRange = 0f..100f, steps = 99,
        modifier = modifier.fillMaxWidth(),
        thumb = {
            Box(Modifier.size(24.dp).shadow(2.dp, CircleShape).background(active, CircleShape)
                .border(3.dp, Color.White, CircleShape))
        },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(6.dp)) {
                val start = if (layoutDirection == LayoutDirection.Rtl) Offset(size.width, center.y) else Offset(0f, center.y)
                val end = if (layoutDirection == LayoutDirection.Rtl) Offset(0f, center.y) else Offset(size.width, center.y)
                drawLine(Color(0xFFE4EAE6), start, end, size.height, StrokeCap.Round)
                val fraction = (state.value / 100f).coerceIn(0f, 1f)
                if (fraction > 0f) drawLine(active, start, Offset(start.x + (end.x - start.x) * fraction, center.y),
                    size.height, StrokeCap.Round)
            }
        })
}
