package com.swpp.licenseplanner.diagnostics

import android.os.Looper
import android.os.SystemClock

/**
 * Deliberate failures for isolated QA installs, which use their own reserved version codes.
 * Distributed evaluator builds do not contain this source set.
 */
object QaStabilityTriggers {
    /** Long enough for a second touch to time out input dispatch, short enough to end on its own. */
    const val MAIN_THREAD_BLOCK_MILLIS = 30_000L

    /** Throws a fixed uncaught exception that carries no app data. */
    fun crash(): Nothing = throw QaTriggeredCrash()

    /** Blocks the foreground main thread so that a further touch makes Android report an ANR. */
    fun blockMainThread(millis: Long = MAIN_THREAD_BLOCK_MILLIS) {
        check(Looper.myLooper() == Looper.getMainLooper()) { "must block the main thread" }
        SystemClock.sleep(millis.coerceIn(0L, MAIN_THREAD_BLOCK_MILLIS))
    }
}

/** The exception the QA crash trigger throws, so its reports are told apart from real crashes. */
class QaTriggeredCrash : RuntimeException("QA crash trigger")
