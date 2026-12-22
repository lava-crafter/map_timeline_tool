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

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.location.LocationManager
import android.text.TextUtils
import android.view.ViewGroup
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lavacrafter.maptimelinetool.R
import com.lavacrafter.maptimelinetool.data.PointEntity
import kotlinx.coroutines.delay
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.views.overlay.mylocation.GpsMyLocationProvider
import org.osmdroid.views.overlay.compass.InternalCompassOrientationProvider
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.views.overlay.MapEventsOverlay
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.infowindow.InfoWindow
import org.osmdroid.views.overlay.infowindow.MarkerInfoWindow
import java.text.SimpleDateFormat
import java.time.ZoneId
import java.util.Date
import java.util.Locale

@SuppressLint("MissingPermission")
@Composable
fun MapScreen(
    points: List<PointEntity>,
    selectedPointId: Long?,
    onEditPoint: (PointEntity) -> Unit,
    /** Changes with every selection, so choosing the same point again moves the map to it again. */
    selectionRequest: Int = 0,
    viewport: MapViewport = remember { MapViewport() },
    isActive: Boolean,
    zoomBehavior: ZoomButtonBehavior,
    markerScale: Float,
    mapAccessPolicy: MapTileAccessPolicy,
    mapTileSourceId: String,
    onMapTileSourceChange: (String) -> Unit,
    onResolveCenterLocation: ((com.lavacrafter.maptimelinetool.domain.model.GeoPoint?) -> Unit) -> Unit,
    onCenterRequest: (() -> Unit)? = null,
    centerResult: CenterLocationResult? = null,
    onCenterResultConsumed: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val resources = androidx.compose.ui.platform.LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var mapView: MapView? by remember { mutableStateOf(null) }
    // Destroyed in the lifecycle effect's onDispose, so recreate them together with that effect.
    val locationProvider = remember(lifecycleOwner) {
        GpsMyLocationProvider(context).apply {
            clearLocationSources()
            addLocationSource(LocationManager.GPS_PROVIDER)
            addLocationSource(LocationManager.NETWORK_PROVIDER)
        }
    }
    val orientationProvider = remember(lifecycleOwner) { InternalCompassOrientationProvider(context) }
    val headingOverlay = remember { HeadingLocationOverlay(context) }
    headingOverlay.invalidateMap = { mapView?.postInvalidateOnAnimation() }
    val today by rememberCurrentLocalDay()
    // The formatter keeps the zone it was created with.
    val sdf = remember(today.zone) { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()) }
    val todayOrderById = remember(points, today) { buildTodayOrder(points, today) }
    var interactionToken by remember { mutableStateOf(0) }
    var showZoomTransient by remember { mutableStateOf(false) }
    val onMapInteraction = rememberUpdatedState {
        interactionToken += 1
        showZoomTransient = true
    }

    LaunchedEffect(isActive, interactionToken) {
        if (!isActive) {
            showZoomTransient = false
            return@LaunchedEffect
        }
        if (interactionToken == 0) return@LaunchedEffect
        val token = interactionToken
        delay(3000L)
        if (interactionToken == token) {
            showZoomTransient = false
        }
    }

    val markerCache = remember { HashMap<Long, Pair<MarkerSignature, Marker>>() }

    // A selection moves the map exactly once: point updates, tab switches and recreation must not pull the
    // user's viewport back to it.
    val selectedTarget = selectedPointId?.let { id -> points.find { it.id == id } }
    LaunchedEffect(selectionRequest, selectedTarget != null, mapView) {
        val map = mapView ?: return@LaunchedEffect
        val target = selectedTarget ?: return@LaunchedEffect
        if (selectionRequest == viewport.handledSelectionRequest) return@LaunchedEffect
        viewport.handledSelectionRequest = selectionRequest
        map.controller.setZoom(16.0)
        map.controller.animateTo(GeoPoint(target.latitude, target.longitude))
        InfoWindow.closeAllInfoWindowsOn(map)
        markerCache[target.id]?.second?.showInfoWindow()
    }

    LaunchedEffect(centerResult?.id, mapView) {
        val result = centerResult ?: return@LaunchedEffect
        val map = mapView ?: return@LaunchedEffect
        val location = result.location
        if (location == null) {
            Toast.makeText(context, resources.getString(R.string.toast_location_failed), Toast.LENGTH_SHORT).show()
        } else {
            map.controller.setZoom(16.0)
            map.controller.setCenter(GeoPoint(location.latitude, location.longitude))
        }
        onCenterResultConsumed(result.id)
    }

    val currentIsActive by rememberUpdatedState(isActive)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    // Resuming after a permission dialog re-checks, so a grant takes effect without restarting.
                    if (currentIsActive && context.hasForegroundLocationPermission()) {
                        locationProvider.startLocationProvider(headingOverlay)
                        orientationProvider.startOrientationProvider(headingOverlay)
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    locationProvider.stopLocationProvider()
                    orientationProvider.stopOrientationProvider()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            locationProvider.stopLocationProvider()
            orientationProvider.stopOrientationProvider()
            locationProvider.destroy()
            orientationProvider.destroy()
        }
    }

    LaunchedEffect(isActive, lifecycleOwner) {
        if (isActive && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            context.hasForegroundLocationPermission()) {
            locationProvider.startLocationProvider(headingOverlay)
            orientationProvider.startOrientationProvider(headingOverlay)
        } else if (!isActive) {
            locationProvider.stopLocationProvider()
            orientationProvider.stopOrientationProvider()
        }
    }

    var lastOverlaySignature by remember { mutableStateOf<MapOverlaySignature?>(null) }
    var overlaysReady by remember { mutableStateOf(false) }
    var hasAutoCentered by remember { mutableStateOf(false) }
    var policyNetworkCheck by remember { mutableStateOf<PolicyAwareNetworkCheck?>(null) }
    var policyFilesystemCache by remember { mutableStateOf<PolicyAwareFilesystemCache?>(null) }

    fun createTileProvider(viewContext: Context, source: ITileSource): OnlineMapTileProvider {
        val networkCheck = PolicyAwareNetworkCheck(viewContext).apply {
            allowNetwork = mapAccessPolicy.allowNetwork
        }
        val filesystemCache = PolicyAwareFilesystemCache(SqlTileWriter()).apply {
            allowWrites = mapAccessPolicy.allowCacheWrites
        }
        policyNetworkCheck = networkCheck
        policyFilesystemCache = filesystemCache
        return OnlineMapTileProvider(viewContext, source, networkCheck, filesystemCache)
    }

    val currentOnEditPoint by rememberUpdatedState(onEditPoint)
    // One bubble per map, not per marker: InfoWindow inflates its view and registers with the map in its
    // constructor, so a window per marker kept a view tree per point and exhausted the heap near 10k points.
    val infoWindowHolder = remember { arrayOfNulls<MarkerInfoWindow>(1) }

    fun pointInfoWindow(map: MapView): MarkerInfoWindow =
        infoWindowHolder[0]?.takeIf { it.mapView === map }
            ?: object : MarkerInfoWindow(org.osmdroid.library.R.layout.bonuspack_bubble, map) {
                init {
                    // osmdroid's own touch listener consumes every touch to close the bubble, so a click
                    // listener would never run.
                    mView.setOnTouchListener(null)
                }

                override fun onOpen(item: Any?) {
                    super.onOpen(item)
                    val point = (item as? Marker)?.relatedObject as? PointEntity
                    mView.setBackgroundColor(INFO_WINDOW_BACKGROUND_COLOR)
                    mView.setOnClickListener {
                        close()
                        point?.let(currentOnEditPoint)
                    }
                }
            }.also { infoWindowHolder[0] = it }

    fun buildPointMarker(map: MapView, p: PointEntity, order: Int?): Marker {
        val color = if (order != null) spectrumColor(order) else DEFAULT_MARKER_COLOR
        val lookDirection = p.toLookDirection()
        val timeDescription = sdf.format(Date(p.timestamp))
        val lookDescription = lookDirection?.let { direction ->
            context.getString(
                R.string.label_sensor_view_direction,
                direction.azimuthDegrees,
                direction.pitchDegrees
            )
        }
        return Marker(map).apply {
            id = p.id.toString()
            position = GeoPoint(p.latitude, p.longitude)
            title = p.title
            // The bubble renders these two as HTML.
            snippet = p.note.toBubbleHtml()
            subDescription = listOfNotNull(timeDescription, lookDescription).joinToString("\n").toBubbleHtml()
            icon = createCounterIcon(context, order?.toString().orEmpty(), color, markerScale)
            // Markers are rebuilt whenever their point's content changes, so this is the latest point.
            relatedObject = p
            infoWindow = pointInfoWindow(map)
            setOnMarkerClickListener { clicked, mapView ->
                InfoWindow.closeAllInfoWindowsOn(mapView)
                clicked.showInfoWindow()
                true
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize().testTag("map_screen")) {
        AndroidView(
            factory = { viewContext ->
                val source = mapTileSourceById(mapTileSourceId).toOsmdroidSource(viewContext)
                val provider = createTileProvider(viewContext, source)
                MapView(viewContext, provider).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    setTileSource(source)
                    // setUseDataConnection must be applied after setTileSource, otherwise the
                    // provider created by setTileSource may reset network behavior.
                    setUseDataConnection(mapAccessPolicy.allowNetwork)
                    tileProvider.setUseDataConnection(mapAccessPolicy.allowNetwork)
                    setMultiTouchControls(true)
                    zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
                    applyZoomLimits(mapTileSourceById(mapTileSourceId))
                    isVerticalMapRepetitionEnabled = false
                    val savedLatitude = viewport.latitude
                    val savedLongitude = viewport.longitude
                    if (savedLatitude != null && savedLongitude != null) {
                        controller.setZoom(viewport.zoom)
                        controller.setCenter(GeoPoint(savedLatitude, savedLongitude))
                        hasAutoCentered = true
                    } else {
                        // Nothing to show yet: an overview instead of open sea at street level.
                        controller.setZoom(OVERVIEW_ZOOM)
                        controller.setCenter(GeoPoint(OVERVIEW_LATITUDE, 0.0))
                    }
                    addMapListener(object : MapListener {
                        override fun onScroll(event: ScrollEvent?): Boolean = onMoved()

                        override fun onZoom(event: ZoomEvent?): Boolean = onMoved()

                        private fun onMoved(): Boolean {
                            if (hasAutoCentered) {
                                viewport.latitude = mapCenter.latitude
                                viewport.longitude = mapCenter.longitude
                                viewport.zoom = zoomLevelDouble
                            }
                            onMapInteraction.value.invoke()
                            return false
                        }
                    })
                    onResume()
                    mapView = this
                }
            },
            onRelease = { map ->
                map.onPause()
                markerCache.clear()
                infoWindowHolder[0] = null
                map.onDetach()
                policyNetworkCheck = null
                policyFilesystemCache = null
                headingOverlay.invalidateMap = null
                headingOverlay.onLocation = null
                mapView = null
            },
            update = { map ->
                val targetSource = mapTileSourceById(mapTileSourceId).toOsmdroidSource(context)
                if (map.tileProvider.tileSource.name() != targetSource.name()) {
                    // Keep late downloads from the old source out of the new source's memory cache.
                    // Replacing only the provider preserves the MapView's viewport and overlays.
                    policyNetworkCheck?.allowNetwork = false
                    policyFilesystemCache?.allowWrites = false
                    map.setTileProvider(createTileProvider(map.context, targetSource))
                    map.setTileSource(targetSource)
                    map.applyZoomLimits(mapTileSourceById(mapTileSourceId))
                }
                policyNetworkCheck?.allowNetwork = mapAccessPolicy.allowNetwork
                policyFilesystemCache?.allowWrites = mapAccessPolicy.allowCacheWrites
                // Important: setUseDataConnection must be called after setTileSource to ensure the internal provider respects it.
                map.setUseDataConnection(mapAccessPolicy.allowNetwork)
                map.tileProvider.setUseDataConnection(mapAccessPolicy.allowNetwork)

                fun autoCenter(latitude: Double, longitude: Double) {
                    if (hasAutoCentered) return
                    hasAutoCentered = true
                    map.controller.setZoom(16.0)
                    map.controller.setCenter(GeoPoint(latitude, longitude))
                }
                points.firstOrNull()?.let { autoCenter(it.latitude, it.longitude) }
                // Without points, go to the first position once, unless the user has already zoomed in somewhere.
                headingOverlay.onLocation = { location ->
                    if (map.zoomLevelDouble <= OVERVIEW_ZOOM) autoCenter(location.latitude, location.longitude)
                }

                val signature = MapOverlaySignature(
                    zone = today.zone,
                    markerScale = markerScale,
                    todayOrderById = todayOrderById,
                    points = points.map { it.toOverlaySignature() }
                )
                if (overlaysReady && signature == lastOverlaySignature) {
                    return@AndroidView
                }
                // Open bubbles may belong to markers being replaced; close them so none shows (or edits) stale data.
                val openPointId = infoWindowHolder[0]?.takeIf { it.isOpen }?.markerReference?.id
                InfoWindow.closeAllInfoWindowsOn(map)
                // Reuse markers (and their icon bitmaps) whose rendered content is unchanged, so a single point
                // update allocates a constant number of markers instead of rebuilding all of them.
                val livePointIds = HashSet<Long>(points.size)
                val markers = points.map { p ->
                    val order = todayOrderById[p.id]
                    val markerSignature = MarkerSignature(p.toOverlaySignature(), order, markerScale, today.zone)
                    livePointIds += p.id
                    val cached = markerCache[p.id]
                    if (cached != null && cached.first == markerSignature) {
                        cached.second
                    } else {
                        cached?.second?.onDetach(map)
                        buildPointMarker(map, p, order).also { markerCache[p.id] = markerSignature to it }
                    }
                }
                val removedIds = markerCache.keys - livePointIds
                removedIds.forEach { id -> markerCache.remove(id)?.second?.onDetach(map) }
                map.overlays.clear()
                map.overlays.addAll(markers)
                openPointId?.let { id -> markers.firstOrNull { it.id == id }?.showInfoWindow() }
                map.overlays.add(
                    MapEventsOverlay(object : MapEventsReceiver {
                        override fun singleTapConfirmedHelper(p: GeoPoint): Boolean {
                            InfoWindow.closeAllInfoWindowsOn(map)
                            return false
                        }

                        override fun longPressHelper(p: GeoPoint): Boolean {
                            val nearest = findNearestPoint(map, points, p, 48f)
                            if (nearest != null) {
                                onEditPoint(nearest)
                                return true
                            }
                            return false
                        }
                    })
                )
                map.overlays.add(headingOverlay)
                map.invalidate()
                lastOverlaySignature = signature
                overlaysReady = true
            }
        )

        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                // Reserve the right-hand column for the layer and zoom buttons; long credits wrap.
                .padding(start = 8.dp, top = 8.dp, end = 76.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ) {
            Text(
                text = stringResource(mapTileSourceById(mapTileSourceId).attributionRes),
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier
                    .testTag("map_attribution")
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }

        FloatingActionButton(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(16.dp),
            onClick = {
                if (onCenterRequest != null) {
                    onCenterRequest()
                } else onResolveCenterLocation { location ->
                    val map = mapView ?: return@onResolveCenterLocation
                    if (location == null) {
                        Toast.makeText(context, resources.getString(R.string.toast_location_failed), Toast.LENGTH_SHORT).show()
                        return@onResolveCenterLocation
                    }
                    map.controller.setZoom(16.0)
                    map.controller.setCenter(GeoPoint(location.latitude, location.longitude))
                }
            }
        ) {
            Icon(
                imageVector = Icons.Default.MyLocation,
                contentDescription = stringResource(R.string.action_center)
            )
        }

        val shouldShowZoom = when (zoomBehavior) {
            ZoomButtonBehavior.HIDE -> false
            ZoomButtonBehavior.WHEN_ACTIVE -> isActive && showZoomTransient
            ZoomButtonBehavior.ALWAYS -> true
        }

        FloatingActionButton(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(16.dp)
                .size(44.dp),
            onClick = {
                if (mapTileSources.isEmpty()) return@FloatingActionButton
                val currentIndex = mapTileSources.indexOfFirst { it.id == mapTileSourceId }
                    .takeIf { it >= 0 }
                    ?: 0
                val nextIndex = (currentIndex + 1) % mapTileSources.size
                onMapTileSourceChange(mapTileSources[nextIndex].id)
            }
        ) {
            Icon(
                imageVector = Icons.Default.Layers,
                contentDescription = stringResource(R.string.action_cycle_map_layer)
            )
        }

        if (shouldShowZoom) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 68.dp, end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FloatingActionButton(
                    modifier = Modifier.size(44.dp),
                    onClick = { mapView?.controller?.zoomIn() }
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Zoom In"
                    )
                }
                FloatingActionButton(
                    modifier = Modifier.size(44.dp),
                    onClick = { mapView?.controller?.zoomOut() }
                ) {
                    Icon(
                        imageVector = Icons.Default.Remove,
                        contentDescription = "Zoom Out"
                    )
                }
            }
        }
    }

}

private const val OVERVIEW_ZOOM = 3.0
private const val OVERVIEW_LATITUDE = 20.0

/** Tiles end at the source's last level; one level more only enlarges them. */
private fun MapView.applyZoomLimits(source: DownloadTileSource) {
    minZoomLevel = OVERVIEW_ZOOM
    maxZoomLevel = source.maxZoom + 1.0
    if (zoomLevelDouble > maxZoomLevel) controller.setZoom(maxZoomLevel)
}

internal fun String.toBubbleHtml(): String = TextUtils.htmlEncode(this).replace("\n", "<br>")

private data class MapOverlaySignature(
    val zone: ZoneId,
    val markerScale: Float,
    val todayOrderById: Map<Long, Int>,
    val points: List<PointOverlaySignature>
)

private data class MarkerSignature(
    val point: PointOverlaySignature,
    val todayOrder: Int?,
    val markerScale: Float,
    val zone: ZoneId
)

private data class PointOverlaySignature(
    val id: Long,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long,
    val title: String,
    val note: String,
    val pressureHpa: Float?,
    val ambientLightLux: Float?,
    val accelerometerX: Float?,
    val accelerometerY: Float?,
    val accelerometerZ: Float?,
    val gyroscopeX: Float?,
    val gyroscopeY: Float?,
    val gyroscopeZ: Float?,
    val magnetometerX: Float?,
    val magnetometerY: Float?,
    val magnetometerZ: Float?
)

private fun PointEntity.toOverlaySignature(): PointOverlaySignature = PointOverlaySignature(
    id = id,
    latitude = latitude,
    longitude = longitude,
    timestamp = timestamp,
    title = title,
    note = note,
    pressureHpa = pressureHpa,
    ambientLightLux = ambientLightLux,
    accelerometerX = accelerometerX,
    accelerometerY = accelerometerY,
    accelerometerZ = accelerometerZ,
    gyroscopeX = gyroscopeX,
    gyroscopeY = gyroscopeY,
    gyroscopeZ = gyroscopeZ,
    magnetometerX = magnetometerX,
    magnetometerY = magnetometerY,
    magnetometerZ = magnetometerZ
)

private fun createCounterIcon(
    context: android.content.Context,
    text: String,
    color: Int,
    scale: Float
): android.graphics.drawable.BitmapDrawable {
    val density = context.resources.displayMetrics.density
    val normalized = scale.coerceIn(0.3f, 1.75f)
    val size = (24 * density * normalized)
        .toInt()
        .coerceIn((10 * density).toInt(), (70 * density).toInt())
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val circlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        style = Paint.Style.FILL
    }
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = Color.WHITE
        textSize = size * 0.45f
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.DEFAULT_BOLD
    }
    canvas.drawCircle(size / 2f, size / 2f, size / 2.2f, circlePaint)
    if (text.isNotBlank()) {
        val y = (size / 2f) - (textPaint.descent() + textPaint.ascent()) / 2
        canvas.drawText(text, size / 2f, y, textPaint)
    }
    return android.graphics.drawable.BitmapDrawable(context.resources, bitmap)
}

private val SPECTRUM_COLORS = listOf(
    Color.parseColor("#F44336"),
    Color.parseColor("#FF9800"),
    Color.parseColor("#FFEB3B"),
    Color.parseColor("#4CAF50"),
    Color.parseColor("#00BCD4"),
    Color.parseColor("#2196F3"),
    Color.parseColor("#9C27B0")
)

private val DEFAULT_MARKER_COLOR = Color.parseColor("#2E7D32")
private val INFO_WINDOW_BACKGROUND_COLOR = Color.parseColor("#FCFCFC")

private fun spectrumColor(order: Int): Int {
    val index = (order - 1).coerceAtLeast(0) % SPECTRUM_COLORS.size
    return SPECTRUM_COLORS[index]
}

// internal for the performance baseline test.
internal fun findNearestPoint(map: MapView, points: List<PointEntity>, target: GeoPoint, maxDp: Float): PointEntity? {
    val projection = map.projection ?: return null
    val targetPx = projection.toPixels(target, Point())
    val density = map.context.resources.displayMetrics.density
    val maxPx = maxDp * density
    var nearest: PointEntity? = null
    var minDist = Float.MAX_VALUE
    points.forEach { p ->
        val px = projection.toPixels(GeoPoint(p.latitude, p.longitude), Point())
        val dx = (px.x - targetPx.x).toFloat()
        val dy = (px.y - targetPx.y).toFloat()
        val dist = kotlin.math.sqrt(dx * dx + dy * dy)
        if (dist < minDist && dist <= maxPx) {
            minDist = dist
            nearest = p
        }
    }
    return nearest
}

private fun android.content.Context.hasForegroundLocationPermission(): Boolean =
    androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_FINE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED ||
        androidx.core.content.ContextCompat.checkSelfPermission(this, android.Manifest.permission.ACCESS_COARSE_LOCATION) ==
        android.content.pm.PackageManager.PERMISSION_GRANTED
