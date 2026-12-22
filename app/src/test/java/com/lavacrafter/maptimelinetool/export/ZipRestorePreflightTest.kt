package com.lavacrafter.maptimelinetool.export

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class ZipRestorePreflightTest {
    private val csv = "name,description,latitude,longitude,time_utc\nP,,10,20,2024-01-01T00:00:00Z\n"
    private val manifest = """{"backup_version":2,"sections":{"points":true,"tags":true,"photos":false,"settings":false}}"""

    @Test fun rejectsTooManyEmptyEntries() {
        val entries = (0..10).map { "unknown_$it" to "" }
        assertThrows(ZipImportLimitExceededException::class.java) {
            restore(zip(entries), ZipImportLimits(maxEntries = 10))
        }
    }

    @Test fun defaultEntryBudgetAcceptsThousandsOfEntriesAndRejectsOverflow() {
        val referencedCsv = buildString {
            append("name,description,latitude,longitude,time_utc,photo_rel_path\n")
            for (index in 0 until 1_201) {
                append("P$index,,10,20,2024-01-01T00:00:00Z,photos/$index.jpg\n")
            }
        }
        val manyEntries = (0 until 1_201).map { "photos/$it.jpg" to "bytes" } + ("points.csv" to referencedCsv)
        val restored = restore(zip(manyEntries))
        assertEquals(1_201, restored.points.size)
        assertEquals(1_201, restored.importedPhotoCount)

        val limits = ZipImportLimits()
        val overflow = (0..limits.maxEntries).map { "unknown_$it" to "" }
        // Isolate the total-entry ceiling from the separate, intentionally smaller unknown-entry cap.
        val failure = assertThrows(ZipImportLimitExceededException::class.java) {
            restore(zip(overflow), limits.copy(maxUnrecognizedEntries = limits.maxEntries + 1))
        }
        assertEquals("Too many archive entries", failure.message)
    }

    @Test fun rejectsTooManyPhotoEntries() {
        val entries = (0..3).map { "photos/$it.jpg" to "bytes" }
        assertThrows(ZipImportLimitExceededException::class.java) {
            restore(zip(entries), ZipImportLimits(maxPhotos = 3))
        }
    }

    /** macOS and Windows add these when the user looks into the folder and zips it again. */
    @Test fun systemFilesInThePhotosFolderDoNotRejectTheBackup() {
        val photoCsv = "name,description,latitude,longitude,time_utc,photo_rel_path,photo_size_bytes,photo_sha256\n" +
            "P,,10,20,2024-01-01T00:00:00Z,photos/a.jpg,5,277089d91c0bdf4f2e6862ba7e4a07605119431f5d13f726dd352b06f1b206a9\n"
        val photoManifest = """{"backup_version":2,"sections":{"points":true,"photos":true},"counts":{"points":1,"photos":1}}"""
        val data = listOf("points.csv" to photoCsv, "photos/a.jpg" to "bytes", "photos/.DS_Store" to "x",
            "photos/._a.jpg" to "x", "photos/Thumbs.db" to "x", "photos/desktop.ini" to "x")
        for (entries in listOf(data, listOf("backup_manifest.json" to photoManifest) + data)) {
            val restored = restore(zip(entries))
            assertEquals(1, restored.importedPhotoCount)
            assertEquals("saved.jpg", restored.points.single().photoPath)
        }
        assertThrows(IllegalArgumentException::class.java) { restore(zip(data + ("photos/other.jpg" to "x"))) }
    }

    @Test fun legacyGeoJsonPhotoReferencesAreResolvedExactlyOnce() {
        val geoJson = """{"type":"FeatureCollection","features":[{"type":"Feature","geometry":{"type":"Point","coordinates":[20,10]},"properties":{"name":"P","timestamp_ms":1710000000000,"photo_rel_path":"photos/a.jpg"}}]}"""
        val restored = restore(zip(listOf("points.geojson" to geoJson, "photos/a.jpg" to "bytes")))
        assertEquals("saved.jpg", restored.points.single().photoPath)
        assertEquals(0, restored.missingPhotoCount)
    }

    @Test fun photosSectionCannotExistWithoutPointsEvenWhenThereAreNoPhotos() {
        for (version in 1..2) {
            val photoOnlyManifest = """{"backup_version":$version,"sections":{"points":false,"photos":true,"tags":false,"settings":false},"counts":{"points":0,"photos":0}}"""
            assertThrows(IllegalArgumentException::class.java) {
                restore(zip(listOf("backup_manifest.json" to photoOnlyManifest)))
            }
        }
    }

    @Test fun rejectsTooManyPointRows() {
        val entry = csv + "Q,,10,20,2024-01-01T00:00:01Z\n"
        assertThrows(ZipImportLimitExceededException::class.java) {
            restore(zip(listOf("points.csv" to entry)), ZipImportLimits(maxPoints = 1))
        }
    }

    @Test fun rejectsBrokenRelations() {
        assertThrows(IllegalArgumentException::class.java) {
            restore(zip(listOf("backup_manifest.json" to manifest, "points.csv" to csv,
                "tags.csv" to "tag_id,name\n1,Work\n",
                "point_tags.csv" to "point_index,tag_id\n1,1\n")))
        }
    }

    /** What 0.1.9 and older wrote after a used tag was deleted or a tag was renamed to blank. */
    @Test fun relationsToDeletedTagsAndBlankTagNamesDoNotRejectTheBackup() {
        val restored = restore(zip(listOf("backup_manifest.json" to manifest, "points.csv" to csv,
            "tags.csv" to "tag_id,name\n1,\n",
            "point_tags.csv" to "point_index,tag_id\n0,1\n0,2\n")))
        assertEquals(1, restored.points.size)
        assertEquals(listOf(ZipImporter.ImportedTag(1L, "tag_1")), restored.tags)
        assertEquals(listOf(1L), restored.pointTags.map { it.legacyTagId })
    }

    @Test fun rejectsMalformedCanonicalPointField() {
        assertThrows(IllegalArgumentException::class.java) {
            restore(zip(listOf("points.csv" to csv.replace("10,20,", "10,20,")
                .replace("2024-01-01T00:00:00Z", "bad time"))))
        }
    }

    @Test fun rejectsTraversalAndOversizedLegacyGeoJson() {
        assertThrows(IllegalArgumentException::class.java) {
            restore(zip(listOf("../points.csv" to csv)))
        }
        assertThrows(ZipImportLimitExceededException::class.java) {
            restore(zip(listOf("points.geojson" to "a".repeat(100))), ZipImportLimits(maxGeoJsonBytes = 64))
        }
    }

    private fun restore(bytes: ByteArray, limits: ZipImportLimits = ZipImportLimits()) =
        ZipImporter.importZip(ByteArrayInputStream(bytes), limits) { _, input ->
            input.readBytes()
            "saved.jpg"
        }

    private fun zip(entries: List<Pair<String, String>>): ByteArray = ByteArrayOutputStream().use { output ->
        ZipOutputStream(output).use { zip ->
            entries.forEach { (name, value) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        output.toByteArray()
    }
}
