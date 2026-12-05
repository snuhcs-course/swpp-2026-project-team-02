package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.time.LocalDate

/** Active plans share today's lower bound; their latest exam ends the union of their periods. */
internal fun isInStudyPeriod(date: LocalDate, today: LocalDate, lastExam: LocalDate?): Boolean =
    lastExam != null && date >= today && date <= lastExam

internal fun studyPeriodEnd(exams: Set<LocalDate>, moving: Boolean, movingExam: LocalDate?): LocalDate? =
    if (moving) movingExam else exams.maxOrNull()

/** A visual treatment only: dates and entries remain clickable and draggable. */
internal fun Modifier.studyPeriodShade(outside: Boolean): Modifier = if (!outside) this else drawWithCache {
    val muted = Paint().apply {
        colorFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.2f) })
    }
    onDrawWithContent {
        drawRect(Color(0xFFEEEEF0))
        drawContext.canvas.saveLayer(Rect(Offset.Zero, size), muted)
        drawContent()
        drawContext.canvas.restore()
        drawRect(Color(0x88D7D8DB))
    }
}

/** Round the visible lower ends of shaded columns, including while the timeline is scrolled. */
internal fun Modifier.studyPeriodViewportEdges(dates: List<LocalDate>, focus: LocalDate, progress: Float,
    today: LocalDate, lastExam: LocalDate?, rail: Dp, end: Dp): Modifier = drawWithCache {
    val leftInset = rail.toPx()
    val width = (size.width - leftInset - end.toPx()).coerceAtLeast(0f)
    val focusIndex = dates.indexOf(focus).coerceAtLeast(0)
    val outline = Path().apply { fillType = PathFillType.EvenOdd; addRect(Rect(Offset.Zero, size)) }
    var index = 0
    while (index < dates.size) {
        if (isInStudyPeriod(dates[index], today, lastExam)) { index++; continue }
        val first = index
        while (index + 1 < dates.size && !isInStudyPeriod(dates[index + 1], today, lastExam)) index++
        val start = calendarZoomColumn(first, dates.size, focusIndex, progress)
        val finish = calendarZoomColumn(index, dates.size, focusIndex, progress)
        val left = (leftInset + width * start.left).coerceAtLeast(leftInset)
        val right = (leftInset + width * (finish.left + finish.width)).coerceAtMost(size.width - end.toPx())
        if (right > left) {
            val radius = minOf(12.dp.toPx(), (right - left) / 2, size.height)
            outline.apply {
                moveTo(left, size.height - radius); lineTo(left, size.height); lineTo(left + radius, size.height)
                quadraticTo(left, size.height, left, size.height - radius); close()
                moveTo(right - radius, size.height); lineTo(right, size.height); lineTo(right, size.height - radius)
                quadraticTo(right, size.height, right - radius, size.height); close()
            }
        }
        index++
    }
    onDrawWithContent { clipPath(outline) { this@onDrawWithContent.drawContent() } }
}
