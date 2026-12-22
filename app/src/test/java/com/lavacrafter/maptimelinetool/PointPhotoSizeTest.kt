package com.lavacrafter.maptimelinetool

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PointPhotoSizeTest {
    @Test fun `compressed photos reach the documented long side and never less`() {
        for ((source, expected) in listOf(
            (4160 to 3120) to (2048 to 1536), (3120 to 4160) to (1536 to 2048), (4032 to 3024) to (2048 to 1536),
            (4097 to 3000) to (2048 to 1500), (8160 to 6120) to (2048 to 1536), (30_000 to 8_000) to (2048 to 546),
            (2048 to 1536) to (2048 to 1536), (800 to 600) to (800 to 600), (30_000 to 1) to (2048 to 1)
        )) assertEquals("$source", expected, compressedPhotoSize(source.first, source.second))
    }

    @Test fun `decoding never goes below the target and stays bounded`() {
        for (side in listOf(1, 2047, 2048, 2049, 4032, 4095, 4096, 4097, 4160, 8160, 12_000, 30_000)) {
            val decoded = side / photoDecodeSampleSize(side, 1)
            assertTrue("$side", decoded >= minOf(side, MAX_COMPRESSED_PHOTO_SIDE))
            assertTrue("$side", decoded < 2 * MAX_COMPRESSED_PHOTO_SIDE)
        }
    }
}
