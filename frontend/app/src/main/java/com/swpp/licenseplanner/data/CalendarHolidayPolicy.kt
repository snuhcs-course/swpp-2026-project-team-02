package com.swpp.licenseplanner.data

import android.provider.CalendarContract.Calendars
import java.util.Locale

/** Source metadata only: an appointment's title must never decide whether it blocks study. */
internal fun isHolidayCalendar(name: String?, displayName: String?, accessLevel: Int): Boolean {
    if (name.orEmpty().trim().lowercase(Locale.ROOT).endsWith("#holiday@group.v.calendar.google.com")) return true
    // OEM feeds do not share a stable identifier. Only exact labels on read-only feeds qualify.
    if (accessLevel < Calendars.CAL_ACCESS_READ || accessLevel >= Calendars.CAL_ACCESS_CONTRIBUTOR) return false
    return displayName.orEmpty().trim().lowercase(Locale.ROOT) in setOf(
        "대한민국의 휴일", "대한민국의 공휴일", "한국의 휴일", "한국 공휴일", "공휴일", "휴일",
        "holidays in south korea", "south korean holidays", "public holidays", "holidays",
    )
}
