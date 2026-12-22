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
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private val generatedShareBackupName = Regex("map_timeline_backup_\\d{8}_\\d{6}(?:_[0-9a-f]{32})?\\.zip")
private val unfinishedShareBackupName = Regex("map_timeline_backup_pending_.*\\.part")

private const val LOW_SPACE_BYTES = 16L * 1024L * 1024L

/**
 * Keep the new share URI usable after the chooser closes; remove old archives on the next share.
 *
 * The previous archive survives a failed share, except when storage ran out: it is a full copy of the user's
 * photos, so keeping it would make every later backup fail the same way.
 */
internal fun createSharedBackupFile(
    directory: File,
    isStorageFull: (File) -> Boolean = { it.usableSpace < LOW_SPACE_BYTES },
    write: (OutputStream) -> Unit
): File {
    if (!directory.isDirectory && !directory.mkdirs()) throw IOException("Cannot create backup share directory")
    val finished = directory.listFiles().orEmpty()
        .filter { it.isFile && generatedShareBackupName.matches(it.name) }
        .sortedByDescending { it.lastModified() }
    finished.drop(1).forEach { it.delete() }
    var storageFull = false
    try {
        return writeSharedBackupFile(directory) { output ->
            try {
                write(output)
            } catch (error: IOException) {
                // Measured before the partial output is deleted, which would hide the shortage.
                storageFull = isStorageFull(directory)
                throw error
            }
        }
    } catch (error: IOException) {
        if (!storageFull || finished.firstOrNull()?.delete() != true) throw error
        return writeSharedBackupFile(directory, write)
    }
}

/** Removes archives left from earlier shares; the receiving app has long read them by [maxAgeMs]. */
internal fun deleteOldSharedBackups(directory: File, nowMs: Long = System.currentTimeMillis(), maxAgeMs: Long = 24 * 60 * 60 * 1000L) {
    directory.listFiles()?.forEach { file ->
        if (file.isFile && nowMs - file.lastModified() > maxAgeMs &&
            (generatedShareBackupName.matches(file.name) || unfinishedShareBackupName.matches(file.name))) {
            file.delete()
        }
    }
}

private fun writeSharedBackupFile(directory: File, write: (OutputStream) -> Unit): File {
    val pending = File.createTempFile("map_timeline_backup_pending_", ".part", directory)
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val destination = File(directory, "map_timeline_backup_${timestamp}_${UUID.randomUUID().toString().replace("-", "")}.zip")
    try {
        pending.outputStream().buffered().use(write)
        if (!pending.renameTo(destination)) throw IOException("Cannot finalize shared backup")
        directory.listFiles()?.forEach { file ->
            if (file.isFile && file != destination &&
                (generatedShareBackupName.matches(file.name) || unfinishedShareBackupName.matches(file.name))) {
                file.delete()
            }
        }
        return destination
    } finally {
        pending.delete()
    }
}
