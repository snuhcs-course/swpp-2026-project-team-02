package com.swpp.licenseplanner.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The note under a session's time that explains why it cannot be moved. */
class PastSessionNoteTest {
    @Test fun aSessionThatAlreadyStartedIsKeptAsARecord() {
        assertEquals("어제까지의 일정은 기록으로 보관되어 날짜와 시간을 수정할 수 없어요.", pastSessionNote(started = true))
    }

    @Test fun aSessionThatHasNotStartedGetsNoPastSessionNote() {
        assertNull(pastSessionNote(started = false))
    }
}
