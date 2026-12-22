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

private const val SECOND_MS = 1_000L

/**
 * Releases up to 0.1.9 exported event times in whole seconds while the database keeps milliseconds, so a
 * whole-second time in a file may stand for any millisecond of that second.
 */
internal fun hasWholeSecondTimestamp(timestampMs: Long): Boolean = Math.floorMod(timestampMs, SECOND_MS) == 0L

/** Finds the stored point an archive row was exported from. Each stored point is matched at most once. */
class ImportPointMatcher(existing: List<Point>) {
    private val byTime = existing.groupBy { Triple(it.timestamp, it.latitude, it.longitude) }
    private val bySecond = existing.groupBy {
        Triple(Math.floorDiv(it.timestamp, SECOND_MS), it.latitude, it.longitude)
    }
    private val matchedIds = mutableSetOf<Long>()

    fun match(imported: Point): Point? {
        val found = pick(byTime[Triple(imported.timestamp, imported.latitude, imported.longitude)], imported)
            ?: if (hasWholeSecondTimestamp(imported.timestamp)) {
                pick(
                    bySecond[Triple(imported.timestamp / SECOND_MS, imported.latitude, imported.longitude)],
                    imported
                )
            } else {
                null
            }
        found?.let { matchedIds += it.id }
        return found
    }

    private fun pick(candidates: List<Point>?, imported: Point): Point? {
        val free = candidates.orEmpty().filterNot { it.id in matchedIds }
        return free.firstOrNull { it.title == imported.title && it.note == imported.note } ?: free.firstOrNull()
    }
}
