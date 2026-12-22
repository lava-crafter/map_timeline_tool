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

import android.app.Application
import android.content.Context
import android.hardware.Sensor
import android.os.SystemClock
import android.util.Log
import com.lavacrafter.maptimelinetool.data.AppDatabase
import com.lavacrafter.maptimelinetool.data.PointRepository
import com.lavacrafter.maptimelinetool.data.SettingsRepository
import com.lavacrafter.maptimelinetool.domain.model.PointSensorSnapshot
import com.lavacrafter.maptimelinetool.domain.port.LocationProvider
import com.lavacrafter.maptimelinetool.domain.port.SensorSnapshotPort
import com.lavacrafter.maptimelinetool.domain.repository.PointRepositoryGateway
import com.lavacrafter.maptimelinetool.domain.usecase.LocationSaveResolver
import com.lavacrafter.maptimelinetool.domain.usecase.PointWriteUseCase
import com.lavacrafter.maptimelinetool.domain.usecase.PhotoCommitGuard
import com.lavacrafter.maptimelinetool.domain.usecase.SettingsManagementUseCase
import com.lavacrafter.maptimelinetool.domain.usecase.TagManagementUseCase
import com.lavacrafter.maptimelinetool.notification.isQuickAddNotificationAvailable
import com.lavacrafter.maptimelinetool.quickadd.QuickAddLocationCache
import com.lavacrafter.maptimelinetool.quickadd.QuickAddPassiveLocationUpdater
import com.lavacrafter.maptimelinetool.quickadd.QuickAddResolver
import com.lavacrafter.maptimelinetool.text.sanitizeTagName
import com.lavacrafter.maptimelinetool.ui.SettingsStore
import com.lavacrafter.maptimelinetool.ui.applyMapCachePolicy
import com.lavacrafter.maptimelinetool.export.ZipRestoreCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import org.osmdroid.config.Configuration

class MapTimelineApp : Application() {
    val graph: AppGraph by lazy { AppGraph(this) }
    val pointRepositoryGateway: PointRepositoryGateway get() = graph.pointRepositoryGateway
    val settingsManagementUseCase: SettingsManagementUseCase get() = graph.settingsManagementUseCase
    val tagManagementUseCase: TagManagementUseCase get() = graph.tagManagementUseCase
    val pointWriteUseCase: PointWriteUseCase get() = graph.pointWriteUseCase

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                graph.zipRestoreCoordinator.recover()
            } catch (error: Exception) {
                Log.e("MapTimelineApp", "Restore journal recovery failed; next restore will retry", error)
            }
            try {
                val removed = graph.pointRepositoryGateway.deleteOrphanPointTags()
                if (removed > 0) Log.i("MapTimelineApp", "Removed $removed orphan point-tag relations")
                // Early builds inserted raw tag names; give blank ones a visible name instead of hiding them.
                graph.pointRepositoryGateway.getAllTags()
                    .filter { sanitizeTagName(it.name).isBlank() }
                    .forEach { graph.pointRepositoryGateway.updateTag(it.copy(name = "tag_${it.id}")) }
            } catch (error: Exception) {
                Log.e("MapTimelineApp", "Startup data repair failed", error)
            }
            deleteOldSharedBackups(File(filesDir, "shared_backups"))
        }
        val config = Configuration.getInstance()
        config.userAgentValue = packageName
        val basePath = File(cacheDir, "osmdroid")
        config.osmdroidBasePath = basePath
        config.osmdroidTileCache = File(basePath, "tiles")
        // The tile DB trims itself once, when it is first opened; apply the cap before any MapView exists.
        applyMapCachePolicy()
        val quickAddEnabled = graph.settingsManagementUseCase.getQuickAddNotificationEnabled()
        graph.quickAddPassiveLocationUpdater.refreshRegistration(
            isQuickAddNotificationAvailable(quickAddEnabled)
        )
    }
}

class AppGraph(
    private val app: Application
) {
    private val database: AppDatabase by lazy { AppDatabase.get(app) }

    val photoCommitGuard = PhotoCommitGuard { path ->
        val file = resolvePointPhotoFile(app, path)
        path == path.trim() && file != null && file.name == path && file.isFile
    }

    val zipRestoreCoordinator: ZipRestoreCoordinator by lazy {
        ZipRestoreCoordinator(app, pointRepositoryGateway, photoCommitGuard = photoCommitGuard)
    }

    val pointRepositoryGateway: PointRepositoryGateway by lazy {
        PointRepository(database, database.pointDao())
    }

    val settingsManagementUseCase: SettingsManagementUseCase by lazy {
        SettingsManagementUseCase(SettingsRepository(app))
    }

    val locationProvider: LocationProvider by lazy {
        val androidProvider = AndroidLocationProvider(app)
        CompositeLocationProvider(
            preferred = GoogleFusedLocationProvider(app),
            fallback = androidProvider
        )
    }

    val locationSaveResolver: LocationSaveResolver by lazy {
        LocationSaveResolver(locationProvider)
    }

    val quickAddLocationCache: QuickAddLocationCache by lazy {
        QuickAddLocationCache(
            elapsedRealtimeNanos = SystemClock::elapsedRealtimeNanos
        )
    }

    val quickAddPassiveLocationUpdater: QuickAddPassiveLocationUpdater by lazy {
        QuickAddPassiveLocationUpdater(app, quickAddLocationCache)
    }

    val quickAddResolver: QuickAddResolver by lazy {
        QuickAddResolver(
            locationProvider = locationProvider,
            locationCache = quickAddLocationCache,
            elapsedRealtimeNanos = SystemClock::elapsedRealtimeNanos,
            addPoint = { title, location, timestamp, onCoreSaved ->
                pointWriteUseCase.addPointWithTags(
                    title = title,
                    note = "",
                    location = location,
                    timestamp = timestamp,
                    tagIds = settingsManagementUseCase.getDefaultTagIds().toSet(),
                    // Quick Add usually runs from a broadcast with no foreground UI, where Android 9+ delivers
                    // silent microphone data; sampling would only spend the receiver's limited time budget.
                    allowNoise = false,
                    onCoreSaved = { onCoreSaved() }
                )
            }
        )
    }

    val sensorSnapshotPort: SensorSnapshotPort by lazy {
        object : SensorSnapshotPort {
            override suspend fun readSnapshot(): PointSensorSnapshot {
                val pressureEnabled = settingsManagementUseCase.getPressureEnabled()
                val ambientLightEnabled = settingsManagementUseCase.getAmbientLightEnabled()
                val accelerometerEnabled = settingsManagementUseCase.getAccelerometerEnabled()
                val gyroscopeEnabled = settingsManagementUseCase.getGyroscopeEnabled()
                val magnetometerEnabled = settingsManagementUseCase.getMagnetometerEnabled()
                val requestedSensorTypes = buildSet {
                    if (pressureEnabled) add(Sensor.TYPE_PRESSURE)
                    if (ambientLightEnabled) add(Sensor.TYPE_LIGHT)
                    if (accelerometerEnabled) add(Sensor.TYPE_ACCELEROMETER)
                    if (gyroscopeEnabled) add(Sensor.TYPE_GYROSCOPE)
                    if (magnetometerEnabled) add(Sensor.TYPE_MAGNETIC_FIELD)
                }
                val raw = com.lavacrafter.maptimelinetool.sensor.captureSensorSnapshot(
                    app,
                    requestedSensorTypes = requestedSensorTypes
                )
                return PointSensorSnapshot(
                    pressureHpa = if (pressureEnabled) raw.pressureHpa else null,
                    ambientLightLux = if (ambientLightEnabled) raw.ambientLightLux else null,
                    accelerometerX = if (accelerometerEnabled) raw.accelerometerX else null,
                    accelerometerY = if (accelerometerEnabled) raw.accelerometerY else null,
                    accelerometerZ = if (accelerometerEnabled) raw.accelerometerZ else null,
                    gyroscopeX = if (gyroscopeEnabled) raw.gyroscopeX else null,
                    gyroscopeY = if (gyroscopeEnabled) raw.gyroscopeY else null,
                    gyroscopeZ = if (gyroscopeEnabled) raw.gyroscopeZ else null,
                    magnetometerX = if (magnetometerEnabled) raw.magnetometerX else null,
                    magnetometerY = if (magnetometerEnabled) raw.magnetometerY else null,
                    magnetometerZ = if (magnetometerEnabled) raw.magnetometerZ else null
                )
            }
        }
    }

    val tagManagementUseCase: TagManagementUseCase by lazy {
        TagManagementUseCase(pointRepositoryGateway, onTagDeleted = { SettingsStore.removeTagId(app, it) })
    }

    val pointWriteUseCase: PointWriteUseCase by lazy {
        PointWriteUseCase(
            repository = pointRepositoryGateway,
            sensorSnapshotPort = sensorSnapshotPort,
            deletePhoto = { photoPath -> deletePointPhotoFile(app, photoPath) },
            shouldCollectNoise = { settingsManagementUseCase.getNoiseEnabled() },
            collectNoiseDb = { com.lavacrafter.maptimelinetool.sensor.captureNoiseDb(app) },
            photoCommitGuard = photoCommitGuard
        )
    }
}

fun Context.appGraph(): AppGraph = (applicationContext as MapTimelineApp).graph
