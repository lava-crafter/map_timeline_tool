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

package com.lavacrafter.maptimelinetool.domain.repository

import com.lavacrafter.maptimelinetool.domain.model.Point
import com.lavacrafter.maptimelinetool.domain.model.Tag
import kotlinx.coroutines.flow.Flow

data class PointTagRelation(val pointId: Long, val tagId: Long)

interface PointRepositoryGateway {
    /** Keeps multi-table repository work atomic without exposing Room to callers. */
    suspend fun <T> inTransaction(block: suspend () -> T): T = block()

    fun observeAll(): Flow<List<Point>>
    suspend fun insert(point: Point): Long
    suspend fun update(point: Point)
    suspend fun updateNoiseDb(pointId: Long, noiseDb: Float?)
    suspend fun delete(point: Point)
    suspend fun getAll(): List<Point>
    suspend fun getById(pointId: Long): Point? = getAll().firstOrNull { it.id == pointId }
    suspend fun isPhotoReferenced(photoPath: String): Boolean = getAll().any { it.photoPath == photoPath }
    suspend fun findByImportKey(timestamp: Long, latitude: Double, longitude: Double): Point?
    /** A point with these coordinates whose time falls into the second starting at [secondStartMs]. */
    suspend fun findByImportKeyInSecond(secondStartMs: Long, latitude: Double, longitude: Double): Point? =
        getAll().firstOrNull {
            it.timestamp in secondStartMs until secondStartMs + 1_000L && it.latitude == latitude && it.longitude == longitude
        }
    suspend fun findByTimestamp(timestamp: Long): Point? = getAll().firstOrNull { it.timestamp == timestamp }
    suspend fun getPageAfterId(afterId: Long, limit: Int): List<Point>

    fun observeTags(): Flow<List<Tag>>
    suspend fun getAllTags(): List<Tag>
    suspend fun insertTag(tag: Tag): Long
    suspend fun updateTag(tag: Tag)
    suspend fun deleteTag(tagId: Long)
    suspend fun insertPointTag(pointId: Long, tagId: Long)
    suspend fun deletePointTag(pointId: Long, tagId: Long)
    suspend fun getTagIdsForPoint(pointId: Long): List<Long>
    suspend fun getAllPointTagRelations(): List<PointTagRelation>
    /** point_tags has no foreign keys, so writers must only link tags that still exist. */
    suspend fun filterExistingTagIds(tagIds: Set<Long>): Set<Long> =
        if (tagIds.isEmpty()) emptySet() else tagIds intersect getAllTags().mapTo(HashSet()) { it.id }
    /** Removes relations left behind by older builds or races; returns the number removed. */
    suspend fun deleteOrphanPointTags(): Int = inTransaction {
        val pointIds = getAll().mapTo(HashSet()) { it.id }
        val tagIds = getAllTags().mapTo(HashSet()) { it.id }
        val orphans = getAllPointTagRelations().filter { it.pointId !in pointIds || it.tagId !in tagIds }
        orphans.forEach { deletePointTag(it.pointId, it.tagId) }
        orphans.size
    }
    fun observePointsForTag(tagId: Long): Flow<List<Point>>
}
