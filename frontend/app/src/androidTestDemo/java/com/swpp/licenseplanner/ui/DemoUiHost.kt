package com.swpp.licenseplanner.ui

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.printToString
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.platform.app.InstrumentationRegistry
import com.swpp.licenseplanner.data.AdjustmentInput
import com.swpp.licenseplanner.data.AdjustmentOutcome
import com.swpp.licenseplanner.data.AdjustmentRepository
import com.swpp.licenseplanner.data.AtomicFilePlanStore
import com.swpp.licenseplanner.data.DemoAdjustmentRepository
import com.swpp.licenseplanner.data.DeleteOutcome
import com.swpp.licenseplanner.data.FlavorRepositories
import com.swpp.licenseplanner.data.LocalPlanStore
import com.swpp.licenseplanner.data.PlanEditRepository
import com.swpp.licenseplanner.data.PlanSnapshot
import com.swpp.licenseplanner.data.PlanOutcome
import com.swpp.licenseplanner.data.PlanStorageScope
import com.swpp.licenseplanner.data.PlanStoreLoad
import com.swpp.licenseplanner.data.PlanningRepository
import com.swpp.licenseplanner.data.ReloadOutcome
import com.swpp.licenseplanner.data.UnavailablePlanEdit
import com.swpp.licenseplanner.data.CalendarReadRepository
import com.swpp.licenseplanner.data.CalendarDisplayOutcome
import com.swpp.licenseplanner.data.CalendarReadOutcome
import com.swpp.licenseplanner.data.CalendarReadWindow
import com.swpp.licenseplanner.data.CalendarBusySnapshot
import com.swpp.licenseplanner.data.CalendarExportRepository
import com.swpp.licenseplanner.data.CalendarDestination
import com.swpp.licenseplanner.data.CalendarListOutcome
import com.swpp.licenseplanner.data.CalendarWriteOutcome
import com.swpp.licenseplanner.domain.CalendarEvent
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.diagnostics.TaskTelemetry
import com.swpp.licenseplanner.ui.theme.LicensePlannerTheme
import java.io.File
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue

internal typealias UiRule = AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>

/** Owns only the test's store and ViewModels; the activity hosts the real navigation. */
internal class DemoUiHost(private val rule: UiRule, private val testName: String) : AutoCloseable {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val directory = File(instrumentation.targetContext.cacheDir, "compose-plans-$testName-${System.nanoTime()}")
        .apply { check(mkdirs()) }
    private val storeContext = object : ContextWrapper(instrumentation.targetContext) {
        override fun getApplicationContext(): Context = this
        override fun getNoBackupFilesDir(): File = directory
    }
    private val oldLocale = Locale.getDefault()
    private val oldTimeZone = TimeZone.getDefault()
    private val oldConfiguration = Configuration(rule.activity.resources.configuration)
    private val diagnostics = File(instrumentation.targetContext.filesDir, "compose-ui-diagnostics/$testName")
    private val current = mutableStateOf<PlanFormViewModel?>(null)
    private var owner: ViewModelStoreOwner? = null
    val adjustmentCalls = AtomicInteger()
    val remainingCalls = AtomicInteger()
    val reassessmentPreviews = AtomicInteger()
    val reassessmentCommits = AtomicInteger()
    val planningCalls = AtomicInteger()
    val questionCalls = AtomicInteger()
    val reloadCalls = AtomicInteger()
    val deletedIdentities = java.util.concurrent.CopyOnWriteArrayList<String>()
    var deleteOutcome: DeleteOutcome = DeleteOutcome.Gone
    var adjustmentOutcome: AdjustmentOutcome? = null
    val holdAdjustment = AtomicReference<CompletableDeferred<Unit>?>(null)
    val holdDeletion = AtomicReference<CompletableDeferred<Unit>?>(null)
    val calendarReads = AtomicInteger()
    val calendarWrites = AtomicInteger()
    val planningRequests = java.util.concurrent.CopyOnWriteArrayList<StudyPlanRequest>()
    @Volatile var calendarOutcome: CalendarReadOutcome = CalendarReadOutcome.Loaded(CalendarBusySnapshot(emptyList(), 0, 0))
    var calendarDisplayOutcome: CalendarDisplayOutcome = CalendarDisplayOutcome.Loaded(emptyList())
    var telemetry = TaskTelemetry.Off
    val holdCalendarReads = AtomicReference<CompletableDeferred<Unit>?>(null)
    val holdPlanning = AtomicReference<CompletableDeferred<Unit>?>(null)
    val destination = CalendarDestination(91, "테스트 전용 캘린더")
    val saveCalls = AtomicInteger()
    var storageScope = PlanStorageScope.DEMO
    /** Read when the view model is created, so set it before [recreate]; demo plans have no server edit by default. */
    var planEditRepository: PlanEditRepository = UnavailablePlanEdit
    var reloadOutcome: ReloadOutcome? = null
    var returnedTopic: String? = null
    /** The device date the report gate reads; by default later than every demo session. */
    @Volatile var deviceDate: LocalDate = LocalDate.of(2030, 1, 1)
    @Volatile var deviceMinute = LocalDate.of(2026, 11, 16).atStartOfDay()
    val adjustmentInputs = java.util.concurrent.CopyOnWriteArrayList<AdjustmentInput>()
    /** While set, every save is refused before any byte is written, as a failed device write. */
    val failSaves = AtomicBoolean(false)
    /** While set, every save waits for it to complete before writing or being refused. */
    val holdSaves = AtomicReference<CompletableDeferred<Unit>?>(null)
    val viewModel: PlanFormViewModel get() = checkNotNull(current.value)
    /** Demo repositories never read the device credential; reading it fails the test. */
    private val noDeviceCredential = com.swpp.licenseplanner.data.DeviceTokenSource { throw AssertionError("demo read the device credential") }

    @Suppress("DEPRECATION")
    fun start() {
        check(diagnostics.deleteRecursively())
        rule.runOnUiThread {
            Locale.setDefault(Locale.US)
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"))
            val configuration = Configuration(oldConfiguration).apply { setLocale(Locale.US) }
            rule.activity.resources.updateConfiguration(configuration, rule.activity.resources.displayMetrics)
        }
        instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, android.Manifest.permission.READ_CALENDAR)
        instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName, android.Manifest.permission.WRITE_CALENDAR)
        freshState()
        rule.setContent {
            LicensePlannerTheme {
                current.value?.let { model -> key(model) { AppNavigation(model) } }
            }
        }
        awaitSaved()
    }

    fun recreate(snapshot: PlanSnapshot? = null) {
        disposeState()
        freshState(snapshot)
        awaitSaved()
    }

    private fun freshState(snapshot: PlanSnapshot? = null) {
        val nextOwner = object : ViewModelStoreOwner { override val viewModelStore = ViewModelStore() }
        val today = LocalDate.of(2026, 11, 16)
        val adjustment = DemoAdjustmentRepository { today.atStartOfDay() }
        val countedAdjustment = object : AdjustmentRepository by adjustment {
            override suspend fun adjust(input: AdjustmentInput): AdjustmentOutcome {
                holdAdjustment.get()?.await()
                return (adjustmentOutcome ?: adjustment.adjust(input)).also {
                    adjustmentInputs += input
                    adjustmentCalls.incrementAndGet()
                }
            }
            override suspend fun reload(scheduleCsvFile: String?): ReloadOutcome {
                reloadCalls.incrementAndGet()
                return reloadOutcome ?: adjustment.reload(scheduleCsvFile)
            }
            override suspend fun delete(scheduleCsvFile: String): DeleteOutcome {
                deletedIdentities += scheduleCsvFile
                holdDeletion.get()?.await()
                return deleteOutcome
            }
        }
        val planning = FlavorRepositories.planningRepository(noDeviceCredential)
        val countedPlanning = object : PlanningRepository {
            override suspend fun generate(request: StudyPlanRequest): PlanOutcome {
                holdPlanning.get()?.await()
                return planning.generate(request).let { outcome ->
                    planningRequests += request
                    planningCalls.incrementAndGet()
                    val topic = returnedTopic
                    if (outcome is PlanOutcome.Success && topic != null) {
                        val target = outcome.response.schedules.first { it.scheduleId.startsWith("study-") }.scheduleId
                        outcome.copy(response = outcome.response.copy(schedules = outcome.response.schedules.map {
                            if (it.scheduleId == target) it.copy(topic = topic) else it
                        }))
                    } else outcome
                }
            }
        }
        val store = AtomicFilePlanStore.open(storeContext, storageScope)
        val failableStore = object : LocalPlanStore by store {
            private var memory = snapshot

            override suspend fun load(): PlanStoreLoad = memory?.let { PlanStoreLoad.Loaded(it) } ?: store.load()

            override suspend fun save(snapshot: PlanSnapshot): Boolean {
                saveCalls.incrementAndGet()
                holdSaves.get()?.await()
                if (failSaves.get()) return false
                if (memory == null) return store.save(snapshot)
                memory = snapshot
                return true
            }
        }
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = PlanFormViewModel(
                questionRepository = object : com.swpp.licenseplanner.data.QuestionRepository {
                    override suspend fun load(certificationId: String) = FlavorRepositories.questionRepository(noDeviceCredential).load(certificationId).also {
                        questionCalls.incrementAndGet()
                    }
                },
                planningRepository = countedPlanning,
                planEditRepository = planEditRepository,
                adjustmentRepository = countedAdjustment,
                today = today,
                planStore = failableStore,
                calendarExportRepository = object : CalendarExportRepository {
                    override suspend fun calendars() = CalendarListOutcome.Loaded(listOf(destination))
                    override suspend fun export(destination: CalendarDestination, events: List<CalendarEvent>): CalendarWriteOutcome {
                        calendarWrites.addAndGet(events.size)
                        return CalendarWriteOutcome.Complete(events.size)
                    }
                },
                calendarReadRepository = object : CalendarReadRepository {
                    override suspend fun readDisplay(window: CalendarReadWindow) = calendarDisplayOutcome

                    override suspend fun read(window: CalendarReadWindow): CalendarReadOutcome {
                        calendarReads.incrementAndGet()
                        val result = calendarOutcome
                        holdCalendarReads.get()?.await()
                        return result
                    }
                },
                currentDate = { deviceDate },
                telemetry = telemetry,
                currentMinute = { deviceMinute },
                calendarVisibility = com.swpp.licenseplanner.data.CalendarVisibilityStore.open(storeContext, storageScope),
                remainingStudyRepository = object : com.swpp.licenseplanner.data.RemainingStudyRepository {
                    private val delegate = com.swpp.licenseplanner.data.DemoRemainingStudyRepository { deviceMinute }
                    override suspend fun replan(input: com.swpp.licenseplanner.data.RemainingStudyInput) = delegate.replan(input).also {
                        remainingCalls.incrementAndGet()
                    }
                },
                reassessmentRepository = object : com.swpp.licenseplanner.data.ReassessmentRepository {
                    private val delegate = com.swpp.licenseplanner.data.DemoReassessmentRepository(
                        com.swpp.licenseplanner.data.DemoReassessmentFixture.byCertification,
                    ) { deviceMinute }
                    override suspend fun questions(certificationId: String) = delegate.questions(certificationId)
                    override suspend fun preview(input: com.swpp.licenseplanner.data.ReassessmentInput) = delegate.preview(input).also {
                        reassessmentPreviews.incrementAndGet()
                    }
                    override suspend fun commit(
                        input: com.swpp.licenseplanner.data.ReassessmentInput,
                        previewed: List<com.swpp.licenseplanner.data.model.ScheduleRow>,
                    ) = delegate.commit(input, previewed).also { reassessmentCommits.incrementAndGet() }
                },
            ) as T
        }
        rule.runOnIdle {
            owner = nextOwner
            current.value = ViewModelProvider(nextOwner, factory)[PlanFormViewModel::class.java]
        }
    }

    private fun disposeState() {
        val job = current.value?.viewModelScope?.coroutineContext?.get(Job)
        rule.runOnIdle { current.value = null }
        rule.waitForIdle()
        rule.runOnIdle { owner?.viewModelStore?.clear(); owner = null }
        runBlocking { job?.join() }
    }

    fun awaitSaved() {
        rule.waitUntil("The test-owned plan store becomes ready", 10_000) {
            viewModel.storage.value == PlanStorage.Ready
        }
        rule.waitForIdle()
    }

    /** A new store/codec read supplements on-screen assertions without priming app state. */
    fun snapshot(): PlanSnapshot = runBlocking {
        val loaded = AtomicFilePlanStore.open(storeContext, storageScope).load()
        check(loaded is PlanStoreLoad.Loaded) { "Test-owned snapshot could not be read: $loaded" }
        loaded.snapshot
    }

    fun snapshotBytes(): ByteArray = File(directory, PlanStorageScope.fileName(storageScope)).readBytes()

    fun seedDraft(draft: com.swpp.licenseplanner.domain.CreationDraft) = runBlocking {
        val store = AtomicFilePlanStore.open(storeContext, storageScope)
        val loaded = store.load() as PlanStoreLoad.Loaded
        check(store.save(loaded.snapshot.copy(creationDraft = draft)))
    }

    fun seedSnapshot(snapshot: PlanSnapshot) = runBlocking {
        val store = AtomicFilePlanStore.open(storeContext, storageScope)
        check(store.load() is PlanStoreLoad.Loaded)
        check(store.save(snapshot))
        check((store.load() as PlanStoreLoad.Loaded).snapshot == snapshot)
    }

    fun capture(label: String) {
        val output = diagnostics.apply { check(mkdirs() || isDirectory) }
        File(output, "$label.txt").writeText(rule.onAllNodes(isRoot(), useUnmergedTree = true).printToString())
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(output, "$label.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        } finally {
            bitmap.recycle()
        }
    }

    @Suppress("DEPRECATION")
    override fun close() {
        try {
            disposeState()
        } finally {
            rule.runOnUiThread {
                rule.activity.resources.updateConfiguration(oldConfiguration, rule.activity.resources.displayMetrics)
                Locale.setDefault(oldLocale)
                TimeZone.setDefault(oldTimeZone)
            }
            assertTrue("Only the test-owned plan directory is removed", directory.deleteRecursively())
            assertTrue("Test-owned plan directory is gone", !directory.exists())
        }
    }
}
