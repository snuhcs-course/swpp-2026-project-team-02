package com.swpp.licenseplanner.data

import androidx.core.util.AtomicFile
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/** Real AndroidX/Android filesystem checks complement the Windows JVM filesystem adapter. */
class AtomicFilePlanStoreIntegrationTest {
    @get:Rule val folder = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private fun file() = AtomicFile(File(folder.root, "snapshot.json"))
    private fun bytes() = AtomicFilePlanStore.AtomicFileBytes(file())

    @Test fun repeatedSavesReplaceTheCommittedSnapshot() {
        assertNull(bytes().read())
        repeat(4) { index ->
            val expected = "snapshot-$index".encodeToByteArray()
            bytes().write(expected)
            assertArrayEquals(expected, bytes().read())
            assertFalse(File(file().baseFile.path + ".new").exists())
        }
    }

    @Test fun interruptedWriteAndLegacyBackupRestoreTheCommittedSnapshot() {
        val previous = "previous snapshot".encodeToByteArray()
        bytes().write(previous)
        file().startWrite().use { it.write("partial".encodeToByteArray()) }
        assertArrayEquals(previous, bytes().read())
        assertFalse(File(file().baseFile.path + ".new").exists())

        val backup = File(file().baseFile.path + ".bak")
        assertTrue(file().baseFile.renameTo(backup))
        file().baseFile.writeText("corrupt replacement")
        assertArrayEquals(previous, bytes().read())
        assertFalse(backup.exists())
        bytes().write("next snapshot".encodeToByteArray())
        assertArrayEquals("next snapshot".encodeToByteArray(), bytes().read())
    }

    @Test fun failedWriteKeepsTheCommittedSnapshotAndAllowsRetry() {
        val previous = "previous snapshot".encodeToByteArray()
        bytes().write(previous)
        val blocker = File(file().baseFile.path + ".new")
        assertTrue(blocker.mkdir())
        try {
            bytes().write("replacement".encodeToByteArray())
            fail("The blocked temporary file must fail the write")
        } catch (_: IOException) {
            assertArrayEquals(previous, file().baseFile.readBytes())
        }
        assertTrue(blocker.delete())
        bytes().write("replacement".encodeToByteArray())
        assertArrayEquals("replacement".encodeToByteArray(), bytes().read())
    }
}
