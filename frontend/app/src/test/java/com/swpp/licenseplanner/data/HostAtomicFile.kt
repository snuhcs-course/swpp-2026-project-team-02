package com.swpp.licenseplanner.data

import androidx.core.util.AtomicFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

/**
 * AndroidX AtomicFile relies on POSIX rename replacing the destination. File.renameTo does
 * not replace an existing destination on Windows, so JVM tests need the host's atomic move
 * primitive instead. Keep AndroidX's read/start/fail behavior, real fsync and real files;
 * propagate I/O failures, with no delete-first or non-atomic fallback.
 *
 * Non-Windows hosts use the unmodified AndroidX class. AtomicFilePlanStoreIntegrationTest
 * exercises unmodified AndroidX on Android, including replacement and legacy recovery.
 */
internal fun hostAtomicFile(file: File): AtomicFile =
    if (System.getProperty("os.name").orEmpty().startsWith("Windows", ignoreCase = true)) WindowsAtomicFile(file)
    else AtomicFile(file)

private class WindowsAtomicFile(file: File) : AtomicFile(file) {
    private fun restoreBackup() {
        val backup = File(baseFile.path + ".bak")
        if (backup.exists()) replace(backup)
    }

    private fun replace(source: File) {
        Files.move(source.toPath(), baseFile.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    override fun startWrite(): FileOutputStream {
        restoreBackup()
        return super.startWrite()
    }

    override fun openRead(): FileInputStream {
        restoreBackup()
        return super.openRead()
    }

    override fun finishWrite(stream: FileOutputStream?) {
        if (stream == null) return
        stream.use { it.fd.sync() }
        replace(File(baseFile.path + ".new"))
    }
}
