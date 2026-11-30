package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Line icons of calendar-prototype, drawn on its 24-unit grid with a 1.8 stroke. */
internal enum class CalendarIcon { Menu, Prev, Next, Search, Help, Alert, Back, Calendar, Edit, Trash, Clock }

@Composable
internal fun CalendarIconGlyph(icon: CalendarIcon, color: Color = Color(0xFF202124), size: Dp = 23.dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) {
        val unit = this.size.width / 24f
        val stroke = Stroke(width = 1.8f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(vararg points: Pair<Float, Float>) {
            val path = Path().apply {
                moveTo(points[0].first * unit, points[0].second * unit)
                points.drop(1).forEach { (x, y) -> lineTo(x * unit, y * unit) }
            }
            drawPath(path, color, style = stroke)
        }
        when (icon) {
            CalendarIcon.Menu -> {
                line(4f to 6f, 20f to 6f)
                line(4f to 12f, 20f to 12f)
                line(4f to 18f, 20f to 18f)
            }
            CalendarIcon.Prev -> line(14f to 7f, 9f to 12f, 14f to 17f)
            CalendarIcon.Back -> line(15f to 5f, 8f to 12f, 15f to 19f)
            CalendarIcon.Alert -> {
                drawCircle(color, 9f * unit, p(12f, 12f), style = stroke)
                line(12f to 7f, 12f to 13f)
                drawCircle(color, 0.9f * unit, p(12f, 17f))
            }
            CalendarIcon.Next -> line(10f to 7f, 15f to 12f, 10f to 17f)
            CalendarIcon.Clock -> {
                drawCircle(color, 9f * unit, p(12f, 12f), style = stroke)
                line(12f to 7.5f, 12f to 12f, 15f to 14f)
            }
            CalendarIcon.Edit -> {
                line(4f to 20f, 8f to 19f, 18.5f to 8.5f, 15.5f to 5.5f, 5f to 16f, 4f to 20f)
                line(13.5f to 7.5f, 16.5f to 10.5f)
            }
            CalendarIcon.Trash -> {
                line(4f to 7f, 20f to 7f)
                line(9f to 7f, 9.5f to 4.5f, 14.5f to 4.5f, 15f to 7f)
                line(6f to 7f, 7f to 20f, 17f to 20f, 18f to 7f)
                line(10f to 11f, 10f to 16f)
                line(14f to 11f, 14f to 16f)
            }
            CalendarIcon.Calendar -> {
                drawRoundRect(color, p(4f, 5f), Size(16f * unit, 15f * unit),
                    androidx.compose.ui.geometry.CornerRadius(2f * unit), style = stroke)
                line(8f to 3f, 8f to 7f)
                line(16f to 3f, 16f to 7f)
                line(4f to 10f, 20f to 10f)
            }
            CalendarIcon.Search -> {
                drawCircle(color, 6.5f * unit, p(10.5f, 10.5f), style = stroke)
                line(16f to 16f, 20.5f to 20.5f)
            }
            CalendarIcon.Help -> {
                drawCircle(color, 9f * unit, p(12f, 12f), style = stroke)
                // M9.5 9 a2.5 2.5 0 1 1 4.4 1.6 c-.9.6-1.9 1-1.9 2.4
                val question = Path().apply {
                    moveTo(9.5f * unit, 9f * unit)
                    arcTo(androidx.compose.ui.geometry.Rect(p(9.5f, 6.5f), Size(5f * unit, 5f * unit)), 180f, 233f, false)
                    cubicTo(13f * unit, 11.2f * unit, 12f * unit, 11.6f * unit, 12f * unit, 13f * unit)
                }
                drawPath(question, color, style = stroke)
                drawCircle(color, 0.9f * unit, p(12f, 17f))
            }
        }
    }
}

/** The prototype's today button: today's day of month in a rounded square. */
internal fun DrawScope.todayBox(color: Color) {
    drawRoundRect(color, size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
        style = Stroke(1.6.dp.toPx()))
}
