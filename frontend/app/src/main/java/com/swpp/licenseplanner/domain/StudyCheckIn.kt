package com.swpp.licenseplanner.domain

/** How a learner reports one study session. */
enum class StudyCheckInStatus { Done, Partly, Missed }

/**
 * The learner's current report for one study session of one plan. [percent] is how much of the
 * session's content is finished: done is 100, missed is 0 and partly is 1 to 99. A report is never
 * inferred from elapsed time or an adjustment selection, and says nothing about mastery.
 */
data class StudyCheckIn(val status: StudyCheckInStatus, val percent: Int) {
    /** Whether the status and percent belong together; stored reports are checked the same way. */
    val isValid: Boolean get() = isValid(status, percent)

    companion object {
        private val WHOLE_PERCENT = Regex("[0-9]+")

        fun isValid(status: StudyCheckInStatus, percent: Int): Boolean = when (status) {
            StudyCheckInStatus.Done -> percent == 100
            StudyCheckInStatus.Partly -> percent in 1..99
            StudyCheckInStatus.Missed -> percent == 0
        }

        /** The status a percent selects: 0 is missed, 100 is done and anything between is partly. */
        fun statusFor(percent: Int): StudyCheckInStatus = when (percent) {
            0 -> StudyCheckInStatus.Missed
            100 -> StudyCheckInStatus.Done
            else -> StudyCheckInStatus.Partly
        }

        /**
         * The percent a chosen [status] gives when the editor currently shows [current]: done is 100,
         * missed is 0, and partly keeps a value from 1 to 99 or becomes 50 from 0 or 100.
         */
        fun onStatus(status: StudyCheckInStatus, current: Int): Int = when (status) {
            StudyCheckInStatus.Done -> 100
            StudyCheckInStatus.Missed -> 0
            StudyCheckInStatus.Partly -> if (current in 1..99) current else 50
        }

        /**
         * A percent typed by the learner: decimal digits only and from 0 to 100. Blank, signed,
         * fractional, nonnumeric and out-of-range text is null rather than repaired.
         */
        fun parsePercent(text: String): Int? {
            if (!WHOLE_PERCENT.matches(text)) return null
            return text.toIntOrNull()?.takeIf { it in 0..100 }
        }

        /**
         * A partly report saved as [actualMinutes] against a row of [scheduledMinutes], as progress:
         * the ratio in percent, rounded half up and clamped to 1 to 99.
         */
        fun partlyFromMinutes(actualMinutes: Int, scheduledMinutes: Long): StudyCheckIn {
            val scheduled = scheduledMinutes.coerceAtLeast(1L)
            val rounded = (actualMinutes.toLong() * 200L + scheduled) / (scheduled * 2L)
            return StudyCheckIn(StudyCheckInStatus.Partly, rounded.coerceIn(1L, 99L).toInt())
        }
    }
}
