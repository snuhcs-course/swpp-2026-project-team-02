package com.swpp.licenseplanner.data

import android.content.Context
import androidx.core.util.AtomicFile
import java.io.File
import kotlinx.serialization.json.Json

/** Display choices live separately from the plan snapshot and use the same storage scope. */
class CalendarVisibilityStore internal constructor(private val bytes: PlanBytes) {
    internal fun load(): Set<Int> = runCatching {
        val saved = bytes.read()?.decodeToString() ?: return emptySet()
        Json.decodeFromString<Set<Int>>(saved).takeIf { hidden -> hidden.all { it > 0 } }.orEmpty()
    }.getOrDefault(emptySet())

    internal fun save(hidden: Set<Int>) {
        runCatching { bytes.write(Json.encodeToString(hidden.sorted()).encodeToByteArray()) }
    }

    companion object {
        internal fun fileName(scope: String) = "calendar-visibility-" + PlanStorageScope.fileName(scope)

        internal fun open(context: Context, scope: String): CalendarVisibilityStore {
            val file = AtomicFile(File(context.applicationContext.noBackupFilesDir, fileName(scope)))
            return CalendarVisibilityStore(AtomicFilePlanStore.AtomicFileBytes(file))
        }
    }
}
