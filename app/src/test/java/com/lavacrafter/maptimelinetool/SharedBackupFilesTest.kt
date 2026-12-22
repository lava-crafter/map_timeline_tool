/*
Copyright 2026 Muchen Jiang (lava-crafter)

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
*/

package com.lavacrafter.maptimelinetool

import java.io.File
import java.io.IOException
import kotlin.io.path.createTempDirectory
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedBackupFilesTest {
    @Test
    fun `next share removes old generated backups but retains current and unrelated files`() {
        val directory = createTempDirectory("shared-backups").toFile()
        try {
            val legacy = File(directory, "map_timeline_backup_20260101_123000.zip").apply { writeText("old") }
            val unrelated = File(directory, "someone_elses_backup.zip").apply { writeText("keep") }
            val first = createSharedBackupFile(directory) { it.write(byteArrayOf(1)) }
            assertTrue(first.exists())
            val second = createSharedBackupFile(directory) { it.write(byteArrayOf(2)) }

            assertFalse(legacy.exists())
            assertFalse(first.exists())
            assertTrue(second.exists())
            assertEquals(listOf(2), second.readBytes().map { it.toInt() })
            assertTrue(unrelated.exists())
            assertEquals(1, directory.listFiles()!!.count { it.extension == "zip" && it.name.startsWith("map_timeline_backup_") })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `failed share removes incomplete output and preserves last finished backup`() {
        val directory = createTempDirectory("shared-backups-failed").toFile()
        try {
            val previous = createSharedBackupFile(directory) { it.write(byteArrayOf(5)) }
            val failure = runCatching {
                createSharedBackupFile(directory) {
                    it.write(byteArrayOf(9))
                    throw IOException("Disk full")
                }
            }.exceptionOrNull()

            assertTrue(failure is IOException)
            assertEquals(listOf(previous), directory.listFiles()!!.toList())
            assertEquals(listOf(5), previous.readBytes().map { it.toInt() })
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `share that runs out of space drops the previous archive and retries once`() {
        val directory = createTempDirectory("shared-backups-full").toFile()
        try {
            val previous = createSharedBackupFile(directory) { it.write(byteArrayOf(5)) }
            var attempts = 0
            val next = createSharedBackupFile(directory, isStorageFull = { true }) {
                attempts++
                if (previous.exists()) throw IOException("No space left on device")
                it.write(byteArrayOf(6))
            }
            assertEquals(2, attempts)
            assertEquals(listOf(next), directory.listFiles()!!.toList())

            var failures = 0
            assertThrows(IOException::class.java) {
                createSharedBackupFile(directory, isStorageFull = { true }) {
                    failures++
                    throw IOException("No space left on device")
                }
            }
            assertEquals(2, failures)
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `startup cleanup removes only old generated archives`() {
        val directory = createTempDirectory("shared-backups-old").toFile()
        try {
            val now = 1_800_000_000_000L
            fun file(name: String, ageHours: Long) = File(directory, name).apply {
                writeText("x"); setLastModified(now - ageHours * 3_600_000L)
            }
            val old = file("map_timeline_backup_20260101_123000.zip", 48)
            val recent = file("map_timeline_backup_20260102_123000.zip", 1)
            val unrelated = file("someone_elses_backup.zip", 48)
            deleteOldSharedBackups(directory, nowMs = now)
            assertFalse(old.exists())
            assertTrue(recent.exists())
            assertTrue(unrelated.exists())
        } finally {
            directory.deleteRecursively()
        }
    }

    @Test
    fun `cancelled share propagates cancellation and preserves the last finished backup`() {
        val directory = createTempDirectory("shared-backups-cancelled").toFile()
        try {
            val previous = createSharedBackupFile(directory) { it.write(byteArrayOf(5)) }
            assertThrows(CancellationException::class.java) {
                createSharedBackupFile(directory) {
                    it.write(byteArrayOf(9))
                    throw CancellationException("Cancelled export")
                }
            }
            assertEquals(listOf(previous), directory.listFiles()!!.toList())
            assertEquals(listOf(5), previous.readBytes().map { it.toInt() })
        } finally {
            directory.deleteRecursively()
        }
    }
}
