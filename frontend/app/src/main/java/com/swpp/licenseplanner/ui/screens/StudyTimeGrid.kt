package com.swpp.licenseplanner.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.swpp.licenseplanner.domain.DayAvailability
import com.swpp.licenseplanner.domain.WeekSource
import com.swpp.licenseplanner.domain.Weekday
import com.swpp.licenseplanner.domain.WindowSpec
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime

private const val CELLS = 48
private const val CELL_MINUTES = 30
private val CellHeight = 24.dp
private val RailWidth = 34.dp
private val Painted = Color(0x4DDC6675)

/** Half-hour cells of one weekday covered by any of its windows; the part after midnight is not shown. */
internal fun gridCells(windows: List<WindowSpec>): BooleanArray {
    val cells = BooleanArray(CELLS)
    for (window in windows) {
        val start = window.start.toSecondOfDay() / 60
        val end = minOf(start + window.durationMinutes, CELLS * CELL_MINUTES)
        for (cell in start / CELL_MINUTES until (end + CELL_MINUTES - 1) / CELL_MINUTES) cells[cell] = true
    }
    return cells
}

/** One window per run of painted cells; a run reaching the last cell ends at midnight. */
internal fun gridWindows(cells: BooleanArray): List<WindowSpec> {
    val windows = mutableListOf<WindowSpec>()
    var cell = 0
    while (cell < cells.size) {
        if (!cells[cell]) { cell++; continue }
        val from = cell
        while (cell < cells.size && cells[cell]) cell++
        windows += WindowSpec(LocalTime.MIN.plusMinutes((from * CELL_MINUTES).toLong()),
            minOf((cell - from) * CELL_MINUTES, WindowSpec.MAX_DURATION_MINUTES))
    }
    return windows
}

/**
 * The window list of one weekday after a stroke that turned [before] into [after]. Only the flipped
 * cells edit the list: a window no flipped cell overlaps or touches keeps its exact start and length
 * (including the part after midnight); painted cells merge with the windows they touch and erased
 * cells trim at the cell edge. A fragment keeps the part after midnight only while it reaches midnight.
 */
internal fun strokeWindows(stored: List<WindowSpec>, before: BooleanArray, after: BooleanArray): List<WindowSpec> {
    val flipped = (0 until CELLS).filter { before[it] != after[it] }
    if (flipped.isEmpty()) return stored
    fun touches(window: WindowSpec, cell: Int): Boolean {
        val start = window.start.toSecondOfDay() / 60
        val end = start + window.durationMinutes
        return start <= (cell + 1) * CELL_MINUTES && end >= cell * CELL_MINUTES
    }
    val affected = stored.filter { window -> flipped.any { touches(window, it) } }
    val untouched = stored - affected.toSet()
    val pieces = affected.map { window ->
        val start = window.start.toSecondOfDay() / 60
        start to start + window.durationMinutes
    } + flipped.filter { after[it] }.map { it * CELL_MINUTES to (it + 1) * CELL_MINUTES }
    val merged = mutableListOf<Pair<Int, Int>>()
    for (piece in pieces.sortedBy { it.first }) {
        val last = merged.lastOrNull()
        if (last != null && piece.first <= last.second) merged[merged.lastIndex] = last.first to maxOf(last.second, piece.second)
        else merged += piece
    }
    var fragments: List<Pair<Int, Int>> = merged
    for (cell in flipped.filter { !after[it] }) {
        val from = cell * CELL_MINUTES
        val to = from + CELL_MINUTES
        fragments = fragments.flatMap { (start, end) ->
            if (end <= from || start >= to) listOf(start to end)
            else listOfNotNull((start to from).takeIf { start < from }, (to to end).takeIf { end > to })
        }
    }
    val rebuilt = fragments.filter { it.first < CELLS * CELL_MINUTES }.map { (start, end) ->
        WindowSpec(LocalTime.MIN.plusMinutes(start.toLong()), minOf(end - start, WindowSpec.MAX_DURATION_MINUTES))
    }
    return (untouched + rebuilt).sortedWith(compareBy({ it.start }, { it.durationMinutes }))
}

/** The complete window lists of the days a stroke flipped a cell on; other days are not part of the result. */
internal fun strokeCommit(
    days: Map<Weekday, DayAvailability>,
    before: Map<Weekday, BooleanArray>,
    after: Map<Weekday, BooleanArray>,
): Map<Weekday, List<WindowSpec>> = Weekday.entries
    .filter { !after.getValue(it).contentEquals(before.getValue(it)) }
    .associateWith { strokeWindows(days[it]?.windows().orEmpty(), before.getValue(it), after.getValue(it)) }

/** The latest stroke: where it was made and the lists of the changed days before and after it. */
internal data class StrokeUndo(
    val week: LocalDate?,
    val weekSource: WeekSource,
    val target: LocalDate?,
    val before: Map<Weekday, List<WindowSpec>>,
    val produced: Map<Weekday, List<WindowSpec>>,
)

internal fun strokeUndo(
    week: LocalDate?,
    weekSource: WeekSource,
    target: LocalDate?,
    days: Map<Weekday, DayAvailability>,
    committed: Map<Weekday, List<WindowSpec>>,
) = StrokeUndo(week, weekSource, target,
    committed.mapValues { days[it.key]?.windows().orEmpty() },
    committed.mapValues { DayAvailability.of(it.value).windows() })

/** Whether the undo still applies: same week, source and target, and the changed days hold what the stroke produced. */
internal fun undoApplies(
    undo: StrokeUndo,
    week: LocalDate?,
    weekSource: WeekSource,
    target: LocalDate?,
    days: Map<Weekday, DayAvailability>,
): Boolean = undo.week == week && undo.weekSource == weekSource && undo.target == target &&
    undo.produced.all { (day, windows) -> days[day]?.windows().orEmpty() == windows }

/**
 * The prototype's 공부 선호 시간표: seven weekday columns of half-hour cells. A stroke that starts on
 * an empty cell paints and one that starts on a painted cell erases; it is committed when the finger
 * lifts, as complete window lists of the changed days. The left hour rail scrolls the grid.
 */
@Composable
internal fun StudyTimeGrid(
    days: Map<Weekday, DayAvailability>,
    monday: LocalDate?,
    weekSource: WeekSource,
    target: LocalDate?,
    enabled: Boolean,
    onCommit: (Map<Weekday, List<WindowSpec>>) -> Unit,
) {
    val density = LocalDensity.current
    val cellPx = with(density) { CellHeight.toPx() }
    val source = remember(days) { Weekday.entries.associateWith { gridCells(days[it]?.windows().orEmpty()) } }
    // The stroke in progress, over a copy of the shown cells; null between strokes.
    var stroke by remember { mutableStateOf<Map<Weekday, BooleanArray>?>(null) }
    var undo by remember { mutableStateOf<StrokeUndo?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { scroll.scrollTo((cellPx * 36 - cellPx * 2).toInt()) }
    LaunchedEffect(undo) { if (undo != null) { delay(6000); undo = null } }
    // Once the shown week, its source, the target or the changed days differ, the undo is gone for good.
    LaunchedEffect(monday, weekSource, target, days) {
        val recorded = undo
        if (recorded != null && !undoApplies(recorded, monday, weekSource, target, days)) undo = null
    }
    val shown = stroke ?: source

    Column(Modifier.padding(top = 14.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White)
        .border(1.dp, Color(0xFFE9E9EC), RoundedCornerShape(10.dp)).testTag("study-time-grid")) {
        Row(Modifier.fillMaxWidth().background(Color(0xFFFAFAFA)).padding(vertical = 9.dp)) {
            Box(Modifier.width(RailWidth))
            Weekday.entries.forEachIndexed { index, day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(day.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = when (day) {
                        Weekday.SUNDAY -> Color(0xFFC96A6A)
                        Weekday.SATURDAY -> Color(0xFF628DBB)
                        else -> Color(0xFF777777)
                    })
                    if (monday != null) Text("${monday.plusDays(index.toLong()).dayOfMonth}", Modifier.padding(top = 4.dp),
                        fontSize = 11.sp, color = Color(0xFF777777))
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE9E9EC))
        Box(Modifier.fillMaxWidth().height(300.dp)) {
            Row(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = false)) {
                // Dragging the hour rail scrolls; the cells keep every touch for painting.
                Box(Modifier.width(RailWidth).height(CellHeight * CELLS)
                    .draggable(rememberDraggableState { delta -> scroll.dispatchRawDelta(-delta) }, Orientation.Vertical)
                    .semantics { contentDescription = "시간표 위아래로 움직이기" }) {
                    for (hour in 0 until 24) {
                        Text("%02d:00".format(hour), Modifier.padding(top = CellHeight * 2 * hour).padding(start = 3.dp)
                            .width(RailWidth - 3.dp), fontSize = 9.sp, color = Color(0xFF999999))
                    }
                }
                Canvas(Modifier.weight(1f).height(CellHeight * CELLS)
                    .semantics { contentDescription = gridDescription(shown) }
                    .pointerInput(enabled, source, monday, weekSource, target) {
                        if (!enabled) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val column = size.width / 7f
                            fun cellAt(offset: Offset): Pair<Weekday, Int>? {
                                val day = (offset.x / column).toInt()
                                val cell = (offset.y / cellPx).toInt()
                                return if (day in 0..6 && cell in 0 until CELLS) Weekday.entries[day] to cell else null
                            }
                            val first = cellAt(down.position) ?: return@awaitEachGesture
                            val working = source.mapValues { it.value.copyOf() }
                            val paint = !working.getValue(first.first)[first.second]
                            fun mark(target: Pair<Weekday, Int>) {
                                working.getValue(target.first)[target.second] = paint
                            }
                            var last = first
                            mark(first)
                            stroke = working.mapValues { it.value.copyOf() }
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) break
                                if (change.positionChange() != Offset.Zero) change.consume()
                                val target = cellAt(change.position) ?: continue
                                if (target == last) continue
                                // Fill every cell between the last and this one, so a quick stroke leaves no gap.
                                if (target.first == last.first) {
                                    val range = if (target.second > last.second) last.second..target.second else target.second..last.second
                                    for (cell in range) mark(target.first to cell)
                                } else mark(target)
                                last = target
                                stroke = working.mapValues { it.value.copyOf() }
                            }
                            val committed = strokeCommit(days, source, working)
                            if (committed.isNotEmpty()) {
                                undo = strokeUndo(monday, weekSource, target, days, committed)
                                onCommit(committed)
                            }
                            stroke = null
                        }
                    }) {
                    val column = size.width / 7f
                    for (day in Weekday.entries) {
                        val cells = shown.getValue(day)
                        val x = column * day.ordinal
                        for (cell in 0 until CELLS) {
                            if (cells[cell]) drawRect(Painted, Offset(x, cell * cellPx), Size(column, cellPx))
                        }
                        drawLine(Color(0xFFEEEEEF), Offset(x, 0f), Offset(x, size.height), 1f)
                    }
                    for (cell in 1 until CELLS) {
                        drawLine(if (cell % 2 == 0) Color(0xFFE7E7EA) else Color(0xFFF3F3F4), Offset(0f, cell * cellPx),
                            Offset(size.width, cell * cellPx), 1f)
                    }
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE9E9EC))
        val pending = undo?.takeIf { undoApplies(it, monday, weekSource, target, days) }
        if (pending != null) Row(Modifier.fillMaxWidth().background(Color(0xFF333A35)).padding(horizontal = 9.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("공부 시간을 변경했어요", Modifier.weight(1f), fontSize = 11.sp, color = Color.White)
            Text("실행 취소", Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                undo = null
                onCommit(pending.before)
            }.padding(horizontal = 8.dp, vertical = 6.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB9E4C7))
        } else Text("빈칸에서 시작하면 칠하기, 칠해진 칸에서 시작하면 지우기예요. 30분 단위로 칠하거나 지워요. 왼쪽 시간 눈금을 끌면 위아래로 움직여요.",
            Modifier.padding(horizontal = 9.dp, vertical = 9.dp), fontSize = 10.sp, lineHeight = 16.sp, color = Color(0xFF999999),
            textAlign = TextAlign.Start)
    }
}

private fun gridDescription(cells: Map<Weekday, BooleanArray>): String {
    fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
    val parts = Weekday.entries.mapNotNull { day ->
        val windows = gridWindows(cells.getValue(day))
        if (windows.isEmpty()) null else day.label + " " + windows.joinToString(", ") { window ->
            val start = window.start.toSecondOfDay() / 60
            clock(start) + "–" + clock(start + window.durationMinutes)
        }
    }
    return "주간 공부 시간표" + if (parts.isEmpty()) ", 칠한 시간 없음" else ": " + parts.joinToString("; ")
}
