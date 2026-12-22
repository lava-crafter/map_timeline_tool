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

package com.lavacrafter.maptimelinetool.export

import com.lavacrafter.maptimelinetool.domain.model.Point
import com.lavacrafter.maptimelinetool.text.sanitizeTagName
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object ZipExporter {
    data class ExportOptions(
        val includePoints: Boolean = true,
        val includeTags: Boolean = true,
        val includeSensors: Boolean = true,
        val includePhotos: Boolean = true
    )

    data class TagRecord(
        val id: Long,
        val name: String
    )

    data class ExportStats(
        val pointCount: Int,
        val photoCount: Int,
        val missingPhotoCount: Int = 0
    )

    private data class PointPhotoMeta(
        val relPath: String? = null,
        val mime: String? = null,
        val sizeBytes: Long? = null,
        val sha256: String? = null
    )

    fun export(
        points: List<Point>,
        outputStream: OutputStream,
        resolvePhotoFile: (String) -> File?,
        options: ExportOptions = ExportOptions(),
        tags: List<TagRecord> = emptyList(),
        pointTagIdsByPointId: Map<Long, List<Long>> = emptyMap(),
        settingsJsonProvider: (() -> String?)? = null,
        appVersion: String? = null
    ): ExportStats {
        require(options.includePoints || !options.includePhotos) {
            "Photos cannot be exported without the points section"
        }
        val sdf = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        val includeTagsInArchive = options.includePoints && options.includeTags
        val exportedTags = if (includeTagsInArchive) tags else emptyList()
        val exportedTagIds = exportedTags.mapTo(mutableSetOf()) { it.id }
        // Case-insensitive like the importer's duplicate check, so IMG.jpg and img.jpg get distinct entry names.
        val photoEntries: MutableMap<String, File> = java.util.TreeMap(String.CASE_INSENSITIVE_ORDER)
        val pointPhotoMeta = points.map { point ->
            buildPhotoMeta(
                point = point,
                resolvePhotoFile = resolvePhotoFile,
                photoEntries = photoEntries,
                includePhotos = options.includePhotos
            )
        }

        // Never hand out a backup that the importer would refuse to restore.
        val limits = ZipImportLimits()
        val relationCount = if (!includeTagsInArchive) 0L else points.sumOf { point ->
            pointTagIdsByPointId[point.id].orEmpty().count { it in exportedTagIds }.toLong()
        }
        check(points.size <= limits.maxPoints && photoEntries.size <= limits.maxPhotos &&
            exportedTags.size <= limits.maxTags && relationCount <= limits.maxRelations) {
            "Too much data for one backup"
        }

        ZipOutputStream(outputStream.buffered()).use { zip ->
            val settingsJson = settingsJsonProvider?.invoke()?.takeIf { it.isNotBlank() }
            val manifestJson = buildBackupManifestJson(
                createdAtUtc = sdf.format(Date()),
                appVersion = appVersion.orEmpty(),
                includePoints = options.includePoints,
                includeTags = includeTagsInArchive,
                includeSensors = options.includeSensors,
                includePhotos = options.includePhotos,
                includeSettings = settingsJson != null,
                pointCount = if (options.includePoints) points.size else 0,
                tagCount = exportedTags.size,
                photoCount = photoEntries.size
            )
            zip.putNextEntry(ZipEntry("backup_manifest.json"))
            zip.write(manifestJson.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            if (options.includePoints) {
                zip.putNextEntry(ZipEntry("points.csv"))
                val writer = OutputStreamWriter(zip, Charsets.UTF_8)
                CsvExporter.writeRow(writer, CsvExporter.headers)
                points.forEachIndexed { index, point ->
                    val meta = pointPhotoMeta.getOrNull(index) ?: PointPhotoMeta()
                    val sensorPressure = point.pressureHpa?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorLight = point.ambientLightLux?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorAccelX = point.accelerometerX?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorAccelY = point.accelerometerY?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorAccelZ = point.accelerometerZ?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorGyroX = point.gyroscopeX?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorGyroY = point.gyroscopeY?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorGyroZ = point.gyroscopeZ?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorMagX = point.magnetometerX?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorMagY = point.magnetometerY?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorMagZ = point.magnetometerZ?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    val sensorNoise = point.noiseDb?.toString().orEmpty().takeIf { options.includeSensors }.orEmpty()
                    CsvExporter.writeRow(
                        writer,
                        listOf(
                            point.title,
                            point.note,
                            point.latitude.toString(),
                            point.longitude.toString(),
                            sdf.format(Date(point.timestamp)),
                            point.locationAccuracyMeters?.toString().orEmpty(),
                            point.locationFixTimeMs?.toString().orEmpty(),
                            point.locationProvider.orEmpty(),
                            sensorPressure,
                            sensorLight,
                            sensorAccelX,
                            sensorAccelY,
                            sensorAccelZ,
                            sensorGyroX,
                            sensorGyroY,
                            sensorGyroZ,
                            sensorMagX,
                            sensorMagY,
                            sensorMagZ,
                            sensorNoise,
                            meta.relPath.orEmpty(),
                            meta.mime.orEmpty(),
                            meta.sizeBytes?.toString().orEmpty(),
                            meta.sha256.orEmpty(),
                            point.timestamp.toString()
                        )
                    )
                }
                writer.flush()
                zip.closeEntry()
            }

            if (includeTagsInArchive) {
                zip.putNextEntry(ZipEntry("tags.csv"))
                val tagWriter = OutputStreamWriter(zip, Charsets.UTF_8)
                CsvExporter.writeRow(tagWriter, listOf("tag_id", "name"))
                exportedTags.forEach { tag ->
                    // Early builds stored unsanitized names; a blank one would make the backup unrestorable.
                    val name = sanitizeTagName(tag.name).ifBlank { "tag_${tag.id}" }
                    CsvExporter.writeRow(tagWriter, listOf(tag.id.toString(), name))
                }
                tagWriter.flush()
                zip.closeEntry()

                zip.putNextEntry(ZipEntry("point_tags.csv"))
                val pointTagWriter = OutputStreamWriter(zip, Charsets.UTF_8)
                CsvExporter.writeRow(pointTagWriter, listOf("point_index", "tag_id"))
                points.forEachIndexed { pointIndex, point ->
                    val tagIds = pointTagIdsByPointId[point.id].orEmpty()
                    tagIds.filter { it in exportedTagIds }.forEach { tagId ->
                        CsvExporter.writeRow(pointTagWriter, listOf(pointIndex.toString(), tagId.toString()))
                    }
                }
                pointTagWriter.flush()
                zip.closeEntry()
            }

            val expectedHashByPath = pointPhotoMeta.mapNotNull { meta -> meta.relPath?.let { it to meta.sha256 } }.toMap()
            photoEntries.forEach { (relPath, file) ->
                zip.putNextEntry(ZipEntry(relPath))
                // points.csv already recorded this file's hash; fail now rather than write an archive whose
                // restore is rejected later because the photo changed in between.
                val digest = MessageDigest.getInstance("SHA-256")
                file.inputStream().buffered().use { input ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        digest.update(buffer, 0, read)
                        zip.write(buffer, 0, read)
                    }
                }
                val actual = digest.digest().joinToString("") { byte -> "%02x".format(byte) }
                if (expectedHashByPath[relPath]?.let { it != actual } == true) {
                    throw IOException("Photo changed during export: $relPath")
                }
                zip.closeEntry()
            }

            if (settingsJson != null) {
                zip.putNextEntry(ZipEntry("settings.json"))
                zip.write(settingsJson.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }

        return ExportStats(
            pointCount = points.size,
            photoCount = photoEntries.size
        )
    }

    private fun buildPhotoMeta(
        point: Point,
        resolvePhotoFile: (String) -> File?,
        photoEntries: MutableMap<String, File>,
        includePhotos: Boolean
    ): PointPhotoMeta {
        if (!includePhotos) return PointPhotoMeta()
        val sourcePath = point.photoPath?.trim().orEmpty()
        if (sourcePath.isEmpty()) return PointPhotoMeta()
        val photoFile = resolvePhotoFile(sourcePath)
        if (photoFile == null || !photoFile.exists() || !photoFile.isFile || !photoFile.canRead()) return PointPhotoMeta()

        var baseName = photoFile.name
            .ifBlank { "photo.bin" }
            .replace(Regex("""[/\\]|\.{2,}"""), "_")
            .replace(Regex("""[\u0000-\u001F\u007F]"""), "_")
        var relPath = "photos/$baseName"
        var suffix = 1
        while (photoEntries.containsKey(relPath) && photoEntries[relPath]?.absolutePath != photoFile.absolutePath) {
            val dot = baseName.lastIndexOf('.')
            val withSuffix = if (dot > 0) {
                "${baseName.substring(0, dot)}_$suffix${baseName.substring(dot)}"
            } else {
                "${baseName}_$suffix"
            }
            relPath = "photos/$withSuffix"
            suffix++
        }
        photoEntries.putIfAbsent(relPath, photoFile)

        return PointPhotoMeta(
            relPath = relPath,
            mime = guessMime(photoFile.extension),
            sizeBytes = photoFile.length(),
            sha256 = sha256(photoFile)
        )
    }

    private fun guessMime(extension: String): String? {
        return when (extension.lowercase()) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            else -> null
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private fun buildBackupManifestJson(
        createdAtUtc: String,
        appVersion: String,
        includePoints: Boolean,
        includeTags: Boolean,
        includeSensors: Boolean,
        includePhotos: Boolean,
        includeSettings: Boolean,
        pointCount: Int,
        tagCount: Int,
        photoCount: Int
    ): String {
        return buildString {
            append('{')
            append("\"backup_version\":2,")
            append("\"created_at_utc\":\"").append(jsonEscape(createdAtUtc)).append("\",")
            append("\"app_version\":\"").append(jsonEscape(appVersion)).append("\",")
            append("\"sections\":{")
            append("\"points\":").append(includePoints).append(',')
            append("\"tags\":").append(includeTags).append(',')
            append("\"sensors\":").append(includeSensors).append(',')
            append("\"photos\":").append(includePhotos).append(',')
            append("\"settings\":").append(includeSettings)
            append("},\"counts\":{")
            append("\"points\":").append(pointCount).append(',')
            append("\"tags\":").append(tagCount).append(',')
            append("\"photos\":").append(photoCount)
            append("}}");
        }
    }

    private fun jsonEscape(value: String): String {
        if (value.isEmpty()) return value
        val builder = StringBuilder(value.length + 8)
        value.forEach { ch ->
            when (ch) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                else -> {
                    if (ch < ' ') {
                        builder.append("\\u")
                        builder.append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        builder.append(ch)
                    }
                }
            }
        }
        return builder.toString()
    }
}
