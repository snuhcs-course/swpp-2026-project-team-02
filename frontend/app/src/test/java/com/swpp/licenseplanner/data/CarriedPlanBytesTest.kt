package com.swpp.licenseplanner.data

import com.swpp.licenseplanner.data.model.StudyPlanResponse
import com.swpp.licenseplanner.domain.Certifications
import com.swpp.licenseplanner.domain.SessionPlan
import com.swpp.licenseplanner.data.model.AssessmentResults
import com.swpp.licenseplanner.data.model.ScheduleRow
import com.swpp.licenseplanner.data.model.StudyPlanRequest
import com.swpp.licenseplanner.data.model.TimeWindow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarriedPlanBytesTest {
    private val old = "live http://swpp26t02.147-46-242-174.sslip.io/api/v1/"
    private val new = "live https://team2.swpp-2026-b.snu.ac.kr/api/v1/"

    @Test fun theHttpsScopeReadsTheSslipScopeUntilItSavesItsOwnSnapshot() = runTest {
        assertEquals(old, PlanStorageScope.predecessor(new))
        val request = StudyPlanRequest(Certifications.all.first().id, "2026/10/05/00/00", "2026/11/16/00/00", "intermediate",
            AssessmentResults(Certifications.all.first().id, emptyList()), 1, mapOf("monday" to listOf(TimeWindow("18:00", "20:00"))))
        val rows = listOf(ScheduleRow("study-1", "2026/10/05/18/00", "2026/10/05/19/00", "함수"))
        val plan = SessionPlan(1, request, false, StudyPlanResponse(rows, "csv", null, "a.csv"), "a.csv")
        val earlier = MemoryPlanBytes(PlanSnapshotCodec.encode(PlanSnapshot(listOf(plan)), old).encodeToByteArray())
        val current = MemoryPlanBytes()
        val store = BytesPlanStore(CarriedPlanBytes(current, earlier, old, new), new)

        val loaded = store.load() as PlanStoreLoad.Loaded
        assertEquals(listOf(1), loaded.snapshot.plans.map { it.ordinal })
        assertNull(current.committed)
        store.save(loaded.snapshot)
        assertEquals(loaded.snapshot.plans, (PlanSnapshotCodec.decode(current.committed!!.decodeToString(), new) as PlanStoreLoad.Loaded).snapshot.plans)
        // The earlier scope keeps its own file unchanged.
        assertEquals(listOf(1), (PlanSnapshotCodec.decode(earlier.committed!!.decodeToString(), old) as PlanStoreLoad.Loaded).snapshot.plans.map { it.ordinal })
    }
}
