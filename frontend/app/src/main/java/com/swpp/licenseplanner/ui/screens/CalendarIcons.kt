package com.swpp.licenseplanner.ui.screens

import com.swpp.licenseplanner.ui.theme.UiColors
import com.swpp.licenseplanner.ui.theme.UiMetrics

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
internal enum class CalendarIcon { Menu, Prev, Next, Search, Help, Alert, Back, Calendar, CalendarCheck, Edit, Trash, Clock, Palette, Settings, Comment, Bell, Close }

@Composable
internal fun CalendarIconGlyph(icon: CalendarIcon, color: Color = UiColors.Ink, size: Dp = UiMetrics.IconSize, modifier: Modifier = Modifier) {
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
            CalendarIcon.Close -> {
                line(6f to 6f, 18f to 18f)
                line(18f to 6f, 6f to 18f)
            }
            CalendarIcon.Bell -> {
                val bell = Path().apply {
                    moveTo(6f * unit, 9f * unit)
                    cubicTo(6f * unit, 5.7f * unit, 8.7f * unit, 3f * unit, 12f * unit, 3f * unit)
                    cubicTo(15.3f * unit, 3f * unit, 18f * unit, 5.7f * unit, 18f * unit, 9f * unit)
                    lineTo(18f * unit, 15f * unit)
                    lineTo(20f * unit, 18f * unit)
                    lineTo(4f * unit, 18f * unit)
                    lineTo(6f * unit, 15f * unit)
                    close()
                }
                drawPath(bell, color, style = stroke)
                line(12f to 1.5f, 12f to 3f)
                val clapper = Path().apply {
                    moveTo(10f * unit, 21f * unit)
                    cubicTo(11f * unit, 22.3f * unit, 13f * unit, 22.3f * unit, 14f * unit, 21f * unit)
                }
                drawPath(clapper, color, style = stroke)
            }
            CalendarIcon.Comment -> {
                line(4f to 4f, 20f to 4f, 20f to 17f, 10f to 17f, 4f to 21f, 4f to 4f)
                line(8f to 9f, 16f to 9f)
                line(8f to 13f, 14f to 13f)
            }
            CalendarIcon.Settings -> {
                val gear = Path().apply {
                    for (index in 0 until 32) {
                        val angle = Math.toRadians(index * 11.25 - 90.0)
                        val radius = if (index % 4 in 1..2) 10f else 8f
                        val x = (12f + kotlin.math.cos(angle).toFloat() * radius) * unit
                        val y = (12f + kotlin.math.sin(angle).toFloat() * radius) * unit
                        if (index == 0) moveTo(x, y) else lineTo(x, y)
                    }
                    close()
                }
                drawPath(gear, color, style = stroke)
                drawCircle(color, 3.2f * unit, p(12f, 12f), style = stroke)
            }
            CalendarIcon.Palette -> {
                val outline = Path().apply {
                    moveTo(12f * unit, 3f * unit)
                    cubicTo(6.5f * unit, 3f * unit, 3f * unit, 7f * unit, 3f * unit, 12f * unit)
                    cubicTo(3f * unit, 17f * unit, 7f * unit, 21f * unit, 12f * unit, 21f * unit)
                    cubicTo(15f * unit, 21f * unit, 15.5f * unit, 19f * unit, 14f * unit, 17f * unit)
                    cubicTo(13f * unit, 15.5f * unit, 14f * unit, 14f * unit, 16f * unit, 14f * unit)
                    cubicTo(19f * unit, 14f * unit, 21f * unit, 13f * unit, 21f * unit, 10.5f * unit)
                    cubicTo(21f * unit, 6f * unit, 17f * unit, 3f * unit, 12f * unit, 3f * unit)
                    close()
                }
                drawPath(outline, color, style = stroke)
                listOf(7f to 10f, 10f to 6.8f, 15f to 7f, 17.5f to 10.5f, 7.5f to 15f).forEach { (x, y) ->
                    drawCircle(color, 1.2f * unit, p(x, y))
                }
            }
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
            CalendarIcon.Calendar, CalendarIcon.CalendarCheck -> {
                drawRoundRect(color, p(4f, 5f), Size(16f * unit, 15f * unit),
                    androidx.compose.ui.geometry.CornerRadius(2f * unit), style = stroke)
                line(8f to 3f, 8f to 7f)
                line(16f to 3f, 16f to 7f)
                line(4f to 10f, 20f to 10f)
                if (icon == CalendarIcon.CalendarCheck) line(8.5f to 14.5f, 11f to 17f, 15.5f to 12.5f)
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
