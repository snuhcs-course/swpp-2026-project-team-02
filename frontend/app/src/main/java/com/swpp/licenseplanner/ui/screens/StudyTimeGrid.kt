package com.swpp.licenseplanner.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.State
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.nativeCanvas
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
import com.swpp.licenseplanner.domain.*
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime

private const val CELLS = 48
private const val CELL_MINUTES = 30
private val CellHeight = 24.dp
private val RailWidth = 34.dp
private val Painted = Color(0x4DDC6675)

private data class PreferenceCellPaint(val fill: State<Color>, val restOpacity: State<Float>)

internal typealias TimeBrush = AvailabilityBrush
internal val TimeBrush.label: String get() = when (this) {
    TimeBrush.Weekly -> "매주 기본"
    TimeBrush.Add -> "이번 주 추가"
    TimeBrush.Exclude -> "이번 주 쉬어요"
}
internal val TimeBrush.color: Color get() = when (this) {
    TimeBrush.Weekly -> Color(0xFFC85D6C)
    TimeBrush.Add -> Color(0xFF4F8CC7)
    TimeBrush.Exclude -> Color(0xFF85858F)
}

/** The brush changes only its own layer; the first cell fixes paint/erase for the whole stroke. */
internal fun brushSelected(brush: TimeBrush, base: Boolean, effective: Boolean): Boolean = when (brush) {
    TimeBrush.Weekly -> base
    TimeBrush.Add -> effective && !base
    TimeBrush.Exclude -> base && !effective
}

internal fun brushValue(brush: TimeBrush, base: Boolean, effective: Boolean, paint: Boolean): Boolean = when (brush) {
    TimeBrush.Weekly -> paint
    TimeBrush.Add -> if (!base) paint else effective
    TimeBrush.Exclude -> if (base) !paint else effective
}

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
    form: PlanFormState,
    sunday: LocalDate?,
    enabled: Boolean,
    onPaint: (LocalDate, TimeBrush, Map<Weekday, Set<Int>>, Boolean) -> Unit,
    onRestore: (AvailabilityPaintState) -> Unit,
    modifier: Modifier = Modifier,
    fullscreen: Boolean = false,
    paintColor: Color = Painted,
    footerAction: (@Composable () -> Unit)? = null,
    brush: TimeBrush = TimeBrush.Weekly,
    existingBusy: List<com.swpp.licenseplanner.domain.AvailabilityBusy> = emptyList(),
    showDates: Boolean = true,
) {
    val cellHeight = if (fullscreen) 30.dp else CellHeight
    val railWidth = if (fullscreen) 38.dp else RailWidth
    val density = LocalDensity.current
    val cellPx = with(density) { cellHeight.toPx() }
    val current = form.paintState()
    var preview by remember { mutableStateOf<PlanFormState?>(null) }
    data class PaintUndo(val week: LocalDate?, val before: AvailabilityPaintState, val after: AvailabilityPaintState)
    var undo by remember { mutableStateOf<PaintUndo?>(null) }
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) { scroll.scrollTo((cellPx * 36 - cellPx * 2).toInt()) }
    LaunchedEffect(undo) { if (undo != null) { delay(6000); undo = null } }
    fun validUndo(recorded: PaintUndo): Boolean = recorded.week == sunday && recorded.after == current
    LaunchedEffect(sunday, current) {
        val recorded = undo
        if (recorded != null && !validUndo(recorded)) undo = null
    }
    val shownForm = preview ?: form
    val shownBase = shownForm.availability
    fun storedWeek(day: Weekday): LocalDate? = sunday?.let { StudyAvailability.mondayOf(availabilityDisplayDate(it, day)) }
    val shownRaw = Weekday.entries.associateWith { day ->
        (storedWeek(day)?.let(shownForm.availabilityOverrides::get) ?: shownBase)[day] ?: DayAvailability()
    }
    val shownRest = Weekday.entries.associateWith { day ->
        storedWeek(day)?.let(shownForm.availabilityRest::get)?.get(day) ?: DayAvailability()
    }
    val base = Weekday.entries.associateWith { gridCells(shownBase[it]?.windows().orEmpty()) }
    val raw = Weekday.entries.associateWith { gridCells(shownRaw[it]?.windows().orEmpty()) }
    val rests = Weekday.entries.associateWith { day ->
        gridCells(shownRest[day]?.windows().orEmpty()).also { cells ->
            for (cell in 0 until CELLS) if (base.getValue(day)[cell] && !raw.getValue(day)[cell]) cells[cell] = true
        }
    }
    val shown = Weekday.entries.associateWith { day -> BooleanArray(CELLS) { raw.getValue(day)[it] && !rests.getValue(day)[it] } }
    // Keep each cell's transition independent, so newly touched cells do not restart earlier fades.
    // Read animation values only inside Canvas: frames redraw without recomposing the editor.
    val animatedCells = key(sunday) {
        Weekday.entries.associateWith { day ->
            List(CELLS) { cell ->
                val rest = rests.getValue(day)[cell]
                val fill = when {
                    rest -> TimeBrush.Exclude.color.copy(alpha = .20f)
                    !base.getValue(day)[cell] && shown.getValue(day)[cell] -> TimeBrush.Add.color.copy(alpha = .28f)
                    base.getValue(day)[cell] -> TimeBrush.Weekly.color.copy(alpha = .28f)
                    else -> Color.White.copy(alpha = 0f)
                }
                PreferenceCellPaint(
                    animateColorAsState(fill, tween(180, easing = FastOutSlowInEasing), label = "preference-cell-fill"),
                    animateFloatAsState(if (rest) 1f else 0f, tween(180, easing = FastOutSlowInEasing), label = "preference-cell-rest"),
                )
            }
        }
    }

    Column(modifier.fillMaxWidth().background(Color.White).then(if (fullscreen) Modifier else
        Modifier.padding(top = 14.dp).clip(RoundedCornerShape(10.dp))
            .border(1.dp, Color(0xFFE9E9EC), RoundedCornerShape(10.dp))).testTag("study-time-grid")) {
        Row(Modifier.fillMaxWidth().background(Color(0xFFFAFAFA)).padding(vertical = 9.dp)) {
            Box(Modifier.width(railWidth))
            availabilityDisplayDays.forEachIndexed { index, day ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(day.label, fontSize = 11.sp, fontWeight = FontWeight.Medium, color = when (day) {
                        Weekday.SUNDAY -> Color(0xFFC96A6A)
                        Weekday.SATURDAY -> Color(0xFF628DBB)
                        else -> Color(0xFF777777)
                    })
                    if (showDates && sunday != null) Text("${sunday.plusDays(index.toLong()).dayOfMonth}", Modifier.padding(top = 4.dp),
                        fontSize = if (fullscreen) 17.sp else 11.sp, color = Color(0xFF777777))
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE9E9EC))
        Box(Modifier.fillMaxWidth().then(if (fullscreen) Modifier.weight(1f) else Modifier.height(300.dp))) {
            Row(Modifier.fillMaxWidth().verticalScroll(scroll, enabled = false)) {
                // Dragging the hour rail scrolls; the cells keep every touch for painting.
                Box(Modifier.width(railWidth).height(cellHeight * CELLS)
                    .draggable(rememberDraggableState { delta -> scroll.dispatchRawDelta(-delta) }, Orientation.Vertical)
                    .semantics { contentDescription = "시간표 위아래로 움직이기" }) {
                    for (hour in 0 until 24) {
                        Text(if (fullscreen) calendarHourLabel(hour) else "%02d:00".format(hour), Modifier.padding(top = cellHeight * 2 * hour).padding(start = 3.dp)
                            .width(railWidth - 3.dp), fontSize = 9.sp, color = Color(0xFF999999))
                    }
                }
                Canvas(Modifier.weight(1f).height(cellHeight * CELLS)
                    .semantics {
                        // Semantics getters throw, so build the whole description before assigning it once.
                        contentDescription = gridDescription(shown) + if (existingBusy.isEmpty()) "" else
                            existingBusy.joinToString(prefix = "; 읽기 전용: ") { "${it.title} ${it.start}–${it.end}" }
                    }
                    .pointerInput(enabled, current, brush, sunday) {
                        if (!enabled || sunday == null) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val column = size.width / 7f
                            fun cellAt(offset: Offset): Pair<Weekday, Int>? {
                                val day = (offset.x / column).toInt()
                                val cell = (offset.y / cellPx).toInt()
                                return if (day in 0..6 && cell in 0 until CELLS) availabilityDisplayDays[day] to cell else null
                            }
                            val first = cellAt(down.position) ?: return@awaitEachGesture
                            val selected = when (brush) {
                                TimeBrush.Weekly -> base.getValue(first.first)[first.second] && !rests.getValue(first.first)[first.second]
                                TimeBrush.Add -> !base.getValue(first.first)[first.second] && shown.getValue(first.first)[first.second]
                                TimeBrush.Exclude -> rests.getValue(first.first)[first.second]
                            }
                            val paint = !selected
                            val touched = mutableMapOf<Weekday, MutableSet<Int>>()
                            fun mark(target: Pair<Weekday, Int>) {
                                touched.getOrPut(target.first) { mutableSetOf() }.add(target.second)
                            }
                            var last = first
                            mark(first)
                            preview = paintDisplayedAvailability(form, sunday, brush, touched, paint)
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
                                preview = paintDisplayedAvailability(form, sunday, brush, touched, paint)
                            }
                            val after = paintDisplayedAvailability(form, sunday, brush, touched, paint).paintState()
                            if (after != current) {
                                undo = PaintUndo(sunday, current, after)
                                availabilityStrokeWeeks(form, sunday, touched, brush).forEach { (week, cells) ->
                                    onPaint(week, brush, cells, paint)
                                }
                            }
                            preview = null
                        }
                    }) {
                    val column = size.width / 7f
                    for ((index, day) in availabilityDisplayDays.withIndex()) {
                        val cells = animatedCells.getValue(day)
                        val x = column * index
                        for (cell in 0 until CELLS) {
                            drawRect(cells[cell].fill.value, Offset(x, cell * cellPx), Size(column, cellPx))
                            val restOpacity = cells[cell].restOpacity.value
                            if (restOpacity > 0f) {
                                for (line in 0..3) drawLine(Color(0x6685858F).copy(alpha = .4f * restOpacity), Offset(x, cell * cellPx + line * cellPx / 4),
                                    Offset(x + column, cell * cellPx + line * cellPx / 4), 1f)
                            }
                        }
                        drawLine(Color(0xFFEEEEEF), Offset(x, 0f), Offset(x, size.height), 1f)
                    }
                    for (cell in 1 until CELLS) {
                        drawLine(if (cell % 2 == 0) Color(0xFFE7E7EA) else Color(0xFFF3F3F4), Offset(0f, cell * cellPx),
                            Offset(size.width, cell * cellPx), 1f)
                    }
                    if (sunday != null) existingBusy.forEach { event ->
                        for (index in 0..6) {
                            val date = sunday.plusDays(index.toLong())
                            val from = maxOf(event.start, date.atStartOfDay())
                            val until = minOf(event.end, date.plusDays(1).atStartOfDay())
                            if (until.isAfter(from)) {
                                val top = java.time.Duration.between(date.atStartOfDay(), from).toMinutes() * cellPx / 30f
                                val height = java.time.Duration.between(from, until).toMinutes() * cellPx / 30f
                                drawRoundRect(Color(0xB8556069), Offset(index * column + 4.dp.toPx(), top + 1.dp.toPx()),
                                    Size((column - 8.dp.toPx()).coerceAtLeast(1f), (height - 2.dp.toPx()).coerceAtLeast(1f)), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                                drawContext.canvas.nativeCanvas.apply {
                                    save()
                                    clipRect(index * column + 6.dp.toPx(), top, (index + 1) * column - 5.dp.toPx(), top + height)
                                    drawText(event.title, index * column + 7.dp.toPx(), top + 14.dp.toPx(), android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                                        color = android.graphics.Color.WHITE; textSize = 10.sp.toPx()
                                    })
                                    restore()
                                }
                            }
                        }
                    }
                }
            }
        }
        HorizontalDivider(color = Color(0xFFE9E9EC))
        val pending = undo?.takeIf { validUndo(it) }
        androidx.compose.animation.AnimatedVisibility(visible = pending != null) {
        Row(Modifier.fillMaxWidth().background(Color(0xFF333A35)).padding(horizontal = 16.dp, vertical = 6.dp)
            .testTag("study-time-undo"),
            verticalAlignment = Alignment.CenterVertically) {
            Text("공부 시간을 변경했어요", Modifier.weight(1f), fontSize = 11.sp, color = Color.White)
            Text("실행 취소", Modifier.clip(RoundedCornerShape(6.dp)).clickable {
                undo = null
                pending?.let { onRestore(it.before) }
            }.padding(horizontal = 8.dp, vertical = 6.dp), fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFFB9E4C7))
        }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).testTag("study-time-hint"),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp)) {
        Text(if (fullscreen) "빈칸은 칠하기 · 칠한 칸은 지우기\n시간 눈금을 끌어 위아래로 이동" else
            "빈칸에서 시작하면 칠하기, 칠해진 칸에서 시작하면 지우기예요. 30분 단위로 칠하거나 지워요. 왼쪽 시간 눈금을 끌면 위아래로 움직여요.",
            Modifier.weight(1f), fontSize = 10.sp, lineHeight = 16.sp, color = Color(0xFF999999),
            textAlign = TextAlign.Start)
        footerAction?.invoke()
        }
    }
}

private fun gridDescription(cells: Map<Weekday, BooleanArray>): String {
    fun clock(minutes: Int) = "%02d:%02d".format(minutes / 60, minutes % 60)
    val parts = availabilityDisplayDays.mapNotNull { day ->
        val windows = gridWindows(cells.getValue(day))
        if (windows.isEmpty()) null else day.label + " " + windows.joinToString(", ") { window ->
            val start = window.start.toSecondOfDay() / 60
            clock(start) + "–" + clock(start + window.durationMinutes)
        }
    }
    return "주간 공부 시간표" + if (parts.isEmpty()) ", 칠한 시간 없음" else ": " + parts.joinToString("; ")
}
