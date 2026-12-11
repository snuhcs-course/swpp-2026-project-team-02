package com.swpp.licenseplanner.data

import android.provider.CalendarContract
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class CalendarHolidayPolicyTest {
    @Test fun sourceIdentityAndReadOnlyLabelsRecognizeHolidayFeeds() {
        assertTrue(isHolidayCalendar("en.south_korea#holiday@group.v.calendar.google.com", "custom", 700))
        assertTrue(isHolidayCalendar("other", "대한민국의 휴일", 200))
        assertTrue(isHolidayCalendar("other", "South Korean Holidays", 200))
        assertFalse(isHolidayCalendar("personal", "대한민국의 휴일", 700))
        assertFalse(isHolidayCalendar("travel", "여행", 200))
        assertFalse(isHolidayCalendar("en.kr#holiday@group.v.calendar.google.com.invalid", "custom", 200))
        assertFalse(isHolidayCalendar(null, null, 0))
    }

    private val date = LocalDate.of(2031, 3, 3)
    private val instance = ProviderCalendarInstance(1, date.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(),
        date.plusDays(1).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli(), true, false)

    private fun row(holiday: Boolean, availability: Int? = CalendarContract.Events.AVAILABILITY_BUSY,
                    status: Int? = CalendarContract.Events.STATUS_CONFIRMED, deleted: Boolean = false,
                    self: Int? = null, description: String? = null) =
        ProviderInstanceRow(instance, status, deleted, availability, self, description, "휴일", holiday)

    @Test fun holidaysRemainVisibleButNeverBlockPlanningRegardlessOfAvailability() {
        listOf(null, CalendarContract.Events.AVAILABILITY_BUSY, CalendarContract.Events.AVAILABILITY_FREE,
            CalendarContract.Events.AVAILABILITY_TENTATIVE).forEach { availability ->
            val raw = row(true, availability)
            assertTrue(eligibleInstances(sequenceOf(raw)).isEmpty())
            val shown = mapDisplayInstances(listOf(raw), CalendarReadWindow(date, date.plusDays(1))).single()
            assertTrue(shown.allDay)
            assertFalse(shown.blocksTime)
        }
    }

    @Test fun ordinaryAllDayAppointmentIncludingOneNamedHolidayStillBlocksTheWholeDay() {
        val raw = row(false)
        val busy = mapCalendarInstances(eligibleInstances(sequenceOf(raw)))
        assertEquals(1, busy.allDayOccurrences)
        assertEquals(date.atStartOfDay(), busy.occurrences.single().start)
        assertEquals(date.plusDays(1).atStartOfDay(), busy.occurrences.single().end)
        assertTrue(mapDisplayInstances(listOf(raw), CalendarReadWindow(date, date.plusDays(1))).single().blocksTime)
    }

    @Test fun invalidHolidayRowsRemainHidden() {
        val rows = listOf(row(true, status = CalendarContract.Events.STATUS_CANCELED), row(true, deleted = true),
            row(true, self = CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED))
        assertTrue(mapDisplayInstances(rows, CalendarReadWindow(date, date.plusDays(1))).isEmpty())
    }
}
