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

import android.graphics.drawable.Drawable
import android.util.Log
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.modules.CantContinueException
import org.osmdroid.tileprovider.modules.IFilesystemCache
import org.osmdroid.tileprovider.modules.TileDownloader
import org.osmdroid.tileprovider.tilesource.BitmapTileSourceBase
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase

private const val TAG = "TimeoutTileDownloader"
private const val CONNECT_TIMEOUT_MS = 15_000
private const val READ_TIMEOUT_MS = 20_000

/**
 * osmdroid's downloader sets no timeouts, and OSM allows only two connections: on a network that drops packets,
 * two stalled requests stop the whole map from loading.
 */
internal class TimeoutTileDownloader : TileDownloader() {
    override fun downloadTile(
        pMapTileIndex: Long,
        redirectCount: Int,
        targetUrl: String,
        pFilesystemCache: IFilesystemCache?,
        pTileSource: OnlineTileSourceBase
    ): Drawable? {
        val userAgent = Configuration.getInstance().userAgentValue
        if (!pTileSource.tileSourcePolicy.acceptsUserAgent(userAgent)) {
            Log.e(TAG, "The tile source does not accept this user agent")
            return null
        }
        var connection: HttpURLConnection? = null
        return try {
            val http = (URL(targetUrl).openConnection() as HttpURLConnection).also { connection = it }
            http.connectTimeout = CONNECT_TIMEOUT_MS
            http.readTimeout = READ_TIMEOUT_MS
            http.setRequestProperty(Configuration.getInstance().userAgentHttpHeader, userAgent)
            if (http.responseCode != HttpURLConnection.HTTP_OK) {
                Log.w(TAG, "Tile request failed: HTTP ${http.responseCode}")
                return null
            }
            val expiresAtMs = pTileSource.tileSourcePolicy.computeExpirationTime(http, System.currentTimeMillis())
            val data = http.inputStream.use { it.readBytes() }
            pFilesystemCache?.saveFile(pTileSource, pMapTileIndex, ByteArrayInputStream(data), expiresAtMs)
            pTileSource.getDrawable(ByteArrayInputStream(data))
        } catch (error: BitmapTileSourceBase.LowMemoryException) {
            throw CantContinueException(error)
        } catch (error: IOException) {
            Log.w(TAG, "Tile request failed: ${error.javaClass.simpleName}")
            null
        } finally {
            connection?.disconnect()
        }
    }
}
