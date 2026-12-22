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

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

/**
 * What the map shows, kept outside [MapScreen]: the map view is destroyed when another tab opens and on every
 * recreation. Plain fields on purpose; they change on every scroll and nothing needs to recompose for them.
 */
class MapViewport(
    var latitude: Double? = null,
    var longitude: Double? = null,
    var zoom: Double = 0.0,
    /** The last selection request the map has already moved to; an older one must not pull the map back. */
    var handledSelectionRequest: Int = 0
) {
    companion object {
        val Saver: Saver<MapViewport, Any> = listSaver(
            save = { listOf(it.latitude ?: Double.NaN, it.longitude ?: Double.NaN, it.zoom, it.handledSelectionRequest.toDouble()) },
            restore = { (latitude, longitude, zoom, handled) ->
                MapViewport(latitude.takeIf(Double::isFinite), longitude.takeIf(Double::isFinite), zoom, handled.toInt())
            }
        )
    }
}
