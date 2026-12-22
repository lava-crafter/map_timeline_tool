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

package com.lavacrafter.maptimelinetool.domain.usecase

import com.lavacrafter.maptimelinetool.domain.model.Point
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImportPointMatcherTest {
    private fun point(id: Long, timestamp: Long, title: String = "P") =
        Point(id = id, timestamp = timestamp, latitude = 1.0, longitude = 2.0, title = title, note = "")

    @Test
    fun `exact time wins over another point of the same second`() {
        val matcher = ImportPointMatcher(listOf(point(1, 5_000), point(2, 5_700)))
        assertEquals(1L, matcher.match(point(0, 5_000))?.id)
        assertEquals(2L, matcher.match(point(0, 5_000))?.id)
        assertNull(matcher.match(point(0, 5_000)))
    }

    @Test
    fun `whole second file rows match by content first`() {
        val matcher = ImportPointMatcher(listOf(point(1, 5_100, "A"), point(2, 5_700, "B")))
        assertEquals(2L, matcher.match(point(0, 5_000, "B"))?.id)
        assertEquals(1L, matcher.match(point(0, 5_000, "renamed"))?.id)
    }

    @Test
    fun `rows with milliseconds or before the epoch are not rounded into a match`() {
        val matcher = ImportPointMatcher(listOf(point(1, 5_100), point(2, -500)))
        assertNull(matcher.match(point(0, 5_200)))
        assertNull(matcher.match(point(0, 0)))
        assertEquals(2L, matcher.match(point(0, -1_000))?.id)
    }
}
