package com.swpp.licenseplanner.data

import android.content.Context
import androidx.core.util.AtomicFile
import java.io.File
import kotlinx.serialization.json.Json

/** Display choices live separately from the plan snapshot and use the same storage scope. */
class CalendarVisibilityStore internal constructor(private val bytes: PlanBytes, private val onSaved: () -> Unit = {}) {
    internal fun load(): Set<Int> = runCatching {
        val saved = bytes.read()?.decodeToString() ?: return emptySet()
        Json.decodeFromString<Set<Int>>(saved).takeIf { hidden -> hidden.all { it > 0 } }.orEmpty()
    }.getOrDefault(emptySet())

    internal fun save(hidden: Set<Int>) {
        runCatching { bytes.write(Json.encodeToString(hidden.sorted()).encodeToByteArray()) }.onSuccess { onSaved() }
    }

    companion object {
        internal fun fileName(scope: String) = "calendar-visibility-" + PlanStorageScope.fileName(scope)

        internal fun open(context: Context, scope: String): CalendarVisibilityStore {
            val dir = context.applicationContext.noBackupFilesDir
            val current = AtomicFilePlanStore.AtomicFileBytes(AtomicFile(File(dir, fileName(scope))))
            // Same backend under an earlier URL: keep its hidden plans until this scope saves its own.
            val earlier = PlanStorageScope.predecessor(scope)?.let { AtomicFilePlanStore.AtomicFileBytes(AtomicFile(File(dir, fileName(it)))) }
            return CalendarVisibilityStore(if (earlier == null) current else object : PlanBytes {
                override fun read(): ByteArray? = current.read() ?: runCatching { earlier.read() }.getOrNull()
                override fun write(bytes: ByteArray) = current.write(bytes)
            }, onSaved = { StudyReminderController.requestRefresh(context) })
        }
    }
}
