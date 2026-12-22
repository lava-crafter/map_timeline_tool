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

package com.lavacrafter.maptimelinetool.ui

import org.osmdroid.config.Configuration

private const val TILE_CACHE_MAX_BYTES = 1024L * 1024L * 1024L

/**
 * One cap for both layers: they share a single tile database, and osmdroid trims it by expiry date regardless of
 * the source. A cap per selected layer deleted the other layer's tiles on a switch, and one below the size older
 * releases allowed (osmdroid's 500 MB trim target) deleted downloaded offline areas on the first start after an
 * update.
 */
fun applyMapCachePolicy() {
    val config = Configuration.getInstance()
    // Never set maxBytes to 0L: SqlTileWriter would then continuously delete ALL cached tiles.
    // MapScreen gates persistent writes separately; cache preferences do not restrict network access.
    config.tileFileSystemCacheMaxBytes = TILE_CACHE_MAX_BYTES
    // osmdroid trims down to this target once the cache exceeds maxBytes; it must stay below the cap.
    config.tileFileSystemCacheTrimBytes = TILE_CACHE_MAX_BYTES / 10 * 8
}
