package com.swpp.licenseplanner.ui.screens

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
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
