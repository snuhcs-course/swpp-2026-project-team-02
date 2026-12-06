package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.ReassessmentRecord
import kotlin.math.roundToInt

internal data class ReassessmentChartPoint(val historyIndex: Int, val record: ReassessmentRecord) {
    val attempt: Int get() = historyIndex + 1
    val percent: Int get() = record.scorePercent
    val label: String get() = "${attempt}차 진단 결과 ${percent}% 보기"
}

/** Keep original history indices so a point opens the corresponding saved attempt. */
internal fun reassessmentChartPoints(records: List<ReassessmentRecord>): List<ReassessmentChartPoint> =
    records.withIndex().filter { it.value.total > 0 }.takeLast(7).map { ReassessmentChartPoint(it.index, it.value) }

internal fun reassessmentChartSeries(points: List<ReassessmentChartPoint>): Map<String, List<IndexedValue<ReassessmentChartPoint>>> =
    listOf("fixed", "adaptive").associateWith { mode -> points.withIndex().filter { it.value.record.scoringMode == mode } }

/** Prototype placement: dates, recent diagnostic graph, then replanning actions. */
@Composable
internal fun ReassessmentScoreChart(records: List<ReassessmentRecord>, isDemo: Boolean,
    onOpenRecord: (Int) -> Unit, onShowAll: () -> Unit) {
    val points = reassessmentChartPoints(records)
    val green = Color(0xFF518967)
    val adaptiveColor = Color(0xFF536DB1)
    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text("최근 자가 진단 결과", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text("자세히 보기", Modifier.clip(CircleShape).clickable(enabled = records.isNotEmpty(), role = Role.Button, onClick = onShowAll)
            .padding(horizontal = 8.dp, vertical = 10.dp), fontSize = 12.sp,
            color = if (records.isEmpty()) Color(0xFFAAAAAA) else green)
    }
    DetailCard {
        Text("최근 7회 · 정답률", fontSize = 11.sp, color = Color(0xFF999999))
        if (points.isNotEmpty()) Text("고정 진단 · 초록   적응형 진단 · 파랑", fontSize = 11.sp, color = Color(0xFF66736B))
        if (points.isEmpty()) {
            Text(REASSESSMENT_HISTORY_EMPTY, Modifier.padding(vertical = 24.dp), fontSize = 13.sp, color = Color(0xFF999999))
            Text("자가 진단을 완료하면 결과가 여기에 쌓여요.", fontSize = 11.sp, color = Color(0xFF999999))
        } else {
            BoxWithConstraints(Modifier.fillMaxWidth().height(180.dp).testTag("reassessment-score-chart")) {
                val density = LocalDensity.current
                val width = with(density) { maxWidth.toPx() }
                val left = with(density) { 30.dp.toPx() }
                val right = width - with(density) { 24.dp.toPx() }
                val top = with(density) { 30.dp.toPx() }
                val bottom = with(density) { 130.dp.toPx() }
                fun x(index: Int): Float = if (points.size == 1) (left + right) / 2 else left + (right - left) * index / (points.size - 1)
                fun y(percent: Int): Float = bottom - (bottom - top) * percent.coerceIn(0, 100) / 100f
                Canvas(Modifier.fillMaxSize()) {
                    listOf(0, 50, 100).forEach { value ->
                        drawLine(Color(0xFFE6ECE8), Offset(left, y(value)), Offset(right, y(value)), 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx())))
                    }
                    for ((mode, series) in reassessmentChartSeries(points)) {
                        val path = Path().apply { series.forEachIndexed { position, point ->
                            if (position == 0) moveTo(x(point.index), y(point.value.percent))
                            else lineTo(x(point.index), y(point.value.percent))
                        } }
                        drawPath(path, if (mode == "fixed") green else adaptiveColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
                    }
                    points.forEachIndexed { index, point ->
                        drawCircle(Color.White, 6.dp.toPx(), Offset(x(index), y(point.percent)))
                        drawCircle(if (point.record.scoringMode == "fixed") green else adaptiveColor, 4.dp.toPx(), Offset(x(index), y(point.percent)))
                    }
                }
                listOf(0, 50, 100).forEach { value ->
                    Text("$value", Modifier.offset { IntOffset(0, (y(value) - 7.dp.toPx()).roundToInt()) },
                        fontSize = 10.sp, color = Color(0xFF999999))
                }
                points.forEachIndexed { index, point ->
                    Text("${point.percent}%", Modifier.align(Alignment.TopStart).offset {
                        IntOffset((x(index) - 20.dp.toPx()).roundToInt(), (y(point.percent) - 23.dp.toPx()).roundToInt())
                    }.width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 10.sp, color = if (point.record.scoringMode == "fixed") green else adaptiveColor, fontWeight = FontWeight.SemiBold)
                    Text("${point.attempt}차", Modifier.offset { IntOffset((x(index) - 20.dp.toPx()).roundToInt(), 150.dp.roundToPx()) }
                        .width(40.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        fontSize = 10.sp, color = Color(0xFF999999))
                    Box(Modifier.offset { IntOffset((x(index) - 24.dp.toPx()).roundToInt(), (y(point.percent) - 24.dp.toPx()).roundToInt()) }
                        .size(48.dp).clip(CircleShape).clickable(role = Role.Button) { onOpenRecord(point.historyIndex) }
                        .semantics { contentDescription = point.label })
                }
            }
            val latest = points.last()
            Text("최근 결과 ${latest.percent}% · ${latest.record.correct}/${latest.record.total}문항 정답",
                fontSize = 12.sp, color = Color(0xFF66736B))
            if (isDemo) Text(REASSESSMENT_DEMO_RECORD, Modifier.padding(top = 6.dp), fontSize = 10.sp, color = green)
        }
    }
}
