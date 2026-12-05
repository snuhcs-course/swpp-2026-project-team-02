package com.swpp.licenseplanner.ui.screens

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewModelScope
import com.swpp.licenseplanner.data.*
import com.swpp.licenseplanner.data.model.*
import com.swpp.licenseplanner.domain.*
import com.swpp.licenseplanner.ui.*
import com.swpp.licenseplanner.ui.theme.LicensePlannerTheme
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.time.Duration
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** ADB-only Demo debug harness: no user store, token, calendar permission, or external API. */
class NetworkRecoveryDemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(statusBarStyle = SystemBarStyle.light(android.graphics.Color.WHITE, android.graphics.Color.WHITE))
        setContent { LicensePlannerTheme {
            var selected by remember { mutableIntStateOf(0) }
            var generation by remember { mutableIntStateOf(0) }
            val fixture = remember(selected, generation) { RecoveryDemoFixture(selected) }
            DisposableEffect(fixture) { onDispose { fixture.close() } }
            val vm = fixture.vm
            val plans by vm.plans.collectAsState()
            val saved by vm.savedPlans.collectAsState()
            val storage by vm.storage.collectAsState()
            val batch by vm.conflictBatch.collectAsState()
            val adjustment by vm.adjustment.collectAsState()
            val status by fixture.status.collectAsState()
            var opened by remember(fixture) { mutableStateOf<Int?>(null) }
            LaunchedEffect(fixture, storage) {
                if (storage == PlanStorage.Ready && vm.conflictBatch.value == null && plans.isNotEmpty()) fixture.startPreview()
            }
            Column(Modifier.fillMaxSize().background(Color.White)) {
                Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 8.dp)) {
                    Text("연결 오류 복구 재현 · 별도 테스트 데이터", fontSize = 12.sp)
                    Row(Modifier.fillMaxWidth()) {
                        listOf("① 재시도 성공", "② 전송 전 실패", "③ 전송 후 끊김").forEachIndexed { index, label ->
                            TextButton(onClick = { selected = index; generation++ }, modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.textButtonColors(contentColor = if (selected == index) Color(0xFF2B8A57) else Color(0xFF555555))) {
                                Text(label, fontSize = 10.sp)
                            }
                        }
                    }
                    Text(status, fontSize = 11.sp, color = Color(0xFF555555))
                    Row {
                        Text("실제 POST ${fixture.posts.get()}회 · 잠금 ${plans.count { it.recovery == PlanRecovery.ReloadRequired }}개", fontSize = 11.sp,
                            modifier = Modifier.weight(1f).padding(top = 12.dp))
                        TextButton(onClick = { fixture.healthy.set(true); fixture.status.value = "연결을 정상화했어요. 다시 적용하거나 최신 계획을 불러오세요." }) { Text("연결 정상화", fontSize = 11.sp) }
                        TextButton(onClick = { generation++ }) { Text("처음부터", fontSize = 11.sp) }
                    }
                }
                Box(Modifier.weight(1f)) {
                    val owner = opened?.let { ordinal -> plans.firstOrNull { it.ordinal == ordinal } }
                    if (owner != null) PlanDetailScreen(owner, PlanStats.of(owner, fixture.today), fixture.today,
                        PlanDetailActions({ opened = null }, {}, {}, "재현 화면에서는 일정 이동만 확인해 주세요.", {}, null,
                            {}, false, {}, {}, {}, {}, {}, reload = planReload(owner, adjustment),
                            onReload = { if (vm.selectPlan(owner.ordinal)) vm.reloadPlan(false) }))
                    else HomeScreen(vm.calendarHome, { fixture.today }, plans, saved, storage, false, {}, {}, {}, { opened = it },
                        onRetryLoad = vm::retryLoad, onRetrySave = vm::retrySave,
                        onReloadPlan = { ordinal -> if (vm.selectPlan(ordinal)) vm.reloadPlan(false) },
                        currentMinute = { fixture.today.atTime(12, 0) }, adjustment = adjustment,
                        phoneDisplay = CalendarDisplay.Ready(CalendarReadWindow(fixture.today, fixture.today.plusMonths(1)), emptyList()),
                        onMoveSubmit = vm::moveFromCalendar,
                        onTimeEditsApply = { sources, edits, consent -> vm.applyCalendarTimeEdits(sources, edits, consent) },
                        conflictBatch = batch,
                        onBatchStart = vm::startConflictBatch,
                        onBatchConfirm = { vm.confirmConflictBatch() },
                        onBatchClose = vm::closeConflictBatch,
                        onBatchRetry = fixture::startPreview,
                        onBatchStage = vm::stageConflictBatch)
                }
            }
        } }
    }
}

private class RecoveryDemoFixture(private val scenario: Int) : AutoCloseable {
    val today = LocalDate.of(2026, 12, 5)
    val healthy = AtomicBoolean(false)
    val posts = AtomicInteger()
    val status = MutableStateFlow("미리보기에서 ‘적용하기’를 눌러 동작을 확인하세요.")
    private val attempts = AtomicInteger()
    private val original = StudyPlanRequest(Certifications.all.first().id, "2026/12/01/00/00", "2026/12/31/00/00", "beginner",
        AssessmentResults(Certifications.all.first().id, emptyList()), 7,
        Weekday.entries.associate { it.key to listOf(TimeWindow("18:00", "22:00")) })
    private val initial = (1..2).map { ordinal -> SessionPlan.register(ordinal, original,
        StudyPlanResponse(listOf(
            ScheduleRow("study-1", "2026/12/05/18/00", "2026/12/05/19/00", if (ordinal == 1) "차트와 분석" else "함수와 데이터 관리"),
            ScheduleRow("study-2", "2026/12/04/18/00", "2026/12/04/19/00", "지난 학습 기록")), scheduleCsvFile = "network-$ordinal.csv"), false) }
    private val remote = initial.associate { it.scheduleCsvFile!! to it.current.schedules }.toMutableMap()
    private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
    private val running = AtomicBoolean(true)
    private val endpoint = "http://127.0.0.1:${server.localPort}/api/v1"
    private val client = createApiHttpClient().newBuilder().addInterceptor { chain ->
        if (chain.request().method == "POST" && !healthy.get() && scenario < 2) {
            val count = attempts.incrementAndGet()
            if (scenario == 1 || count == 1) {
                status.value = if (count == 1) "전송 전 연결 실패 · 안전한 자동 재시도 1회" else "전송 전에 두 번 실패했어요. 계획은 잠그지 않아요."
                throw SocketException("Connection reset (debug injection before headers)")
            }
        }
        chain.proceed(chain.request())
    }.build()
    private val store = object : LocalPlanStore {
        var snapshot = PlanSnapshot(initial)
        override suspend fun load() = PlanStoreLoad.Loaded(snapshot)
        override suspend fun save(snapshot: PlanSnapshot): Boolean { this.snapshot = snapshot; return true }
    }
    val vm = PlanFormViewModel(object : QuestionRepository {
        override suspend fun load(certificationId: String) = QuestionOutcome.Loaded(emptyList())
    }, object : PlanningRepository {
        override suspend fun generate(request: StudyPlanRequest) = PlanOutcome.Failure(ApiError.Configuration)
    }, LiveAdjustmentRepository(endpoint, client), today = today, planStore = store,
        calendarReadRepository = object : CalendarReadRepository {
            override suspend fun read(window: CalendarReadWindow) = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0))
        }, currentDate = { today }, currentMinute = { today.atTime(12, 0) },
        planEditRepository = LivePlanEditRepository(endpoint, client))
    init {
        vm.calendarHome.todayOpen = false
        vm.calendarHome.show(CalendarView.Week, today)
        thread(name = "recovery-demo-loopback", isDaemon = true) {
            while (running.get()) try { server.accept().use(::serve) } catch (_: Exception) { }
        }
    }
    fun startPreview() { vm.startConflictBatch(listOf(1 to "study-1", 2 to "study-1")) }
    private fun serve(socket: Socket) {
        socket.soTimeout = 5_000
        val input = socket.getInputStream().buffered()
        val header = ByteArrayOutputStream()
        var last = ""
        while (!last.endsWith("\r\n\r\n")) {
            val byte = input.read(); if (byte < 0) return
            header.write(byte); last = (last + byte.toChar()).takeLast(4)
            require(header.size() < 32_768)
        }
        val head = header.toString("US-ASCII")
        val length = Regex("(?im)^Content-Length: (\\d+)").find(head)?.groupValues?.get(1)?.toInt() ?: 0
        val payload = ByteArray(length)
        var read = 0
        while (read < length) { val count = input.read(payload, read, length - read); if (count < 0) return; read += count }
        val isPost = head.startsWith("POST ")
        val response = if (!isPost) buildJsonObject {
            put("plans", buildJsonArray { remote.forEach { (file, rows) -> add(buildJsonObject {
                put("schedule_csv_file", file); put("revision", "r1")
                put("schedules", ApiJson.encodeToJsonElement(ListSerializer(ScheduleRow.serializer()), rows))
            }) } })
        } else {
            posts.incrementAndGet()
            val body = ApiJson.parseToJsonElement(payload.decodeToString()).jsonObject
            val file = body.getValue("schedule_csv_file").jsonPrimitive.content
            var rows = remote.getValue(file)
            for (move in body.getValue("moves").jsonArray) {
                val fields = move.jsonObject
                val id = fields.getValue("schedule_id").jsonPrimitive.content
                val start = WireDateTime.parseOrNull(fields.getValue("new_start_date").jsonPrimitive.content)!!
                rows = rows.map { row -> if (row.scheduleId != id) row else {
                    val minutes = Duration.between(WireDateTime.parseOrNull(row.startDate), WireDateTime.parseOrNull(row.endDate)).toMinutes()
                    row.copy(startDate = WireDateTime.format(start), endDate = WireDateTime.format(start.plusMinutes(minutes)))
                } }
            }
            remote[file] = rows
            if (scenario == 2 && !healthy.get()) {
                status.value = "POST 전송 후 연결을 끊었어요. 서버에는 반영됐으니 ‘최신 계획 불러오기’로 확인하세요."
                return
            }
            status.value = "정상 반영 완료 · 실제 이동 요청은 ${posts.get()}회 전송됐어요."
            buildJsonObject {
                put("action", "edited_schedule"); put("schedule_csv_file", file); put("revision", "r2")
                put("exam_date", original.examDate)
                put("schedules", ApiJson.encodeToJsonElement(ListSerializer(ScheduleRow.serializer()), rows))
            }
        }
        if (!isPost && posts.get() > 0) status.value = "최신 계획을 서버에서 읽었어요. 요청을 다시 보내지는 않았어요."
        val bytes = response.toString().toByteArray(Charsets.UTF_8)
        socket.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes); flush()
        }
    }
    override fun close() { running.set(false); server.close(); vm.viewModelScope.cancel(); client.connectionPool.evictAll() }
}
