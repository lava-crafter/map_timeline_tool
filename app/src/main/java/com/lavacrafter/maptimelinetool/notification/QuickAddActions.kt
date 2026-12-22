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

package com.lavacrafter.maptimelinetool.notification

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.lavacrafter.maptimelinetool.R
import com.lavacrafter.maptimelinetool.quickadd.QuickAddActivity

private const val QUICK_ADD_NOTIFICATION_ID = 1001
private const val QUICK_ADD_NOTIFICATION_CHANNEL_ID = "quick_add_channel"
/** Results are shown in the Quick Add window now; drop the channels earlier releases created for them. */
private val RETIRED_CHANNEL_IDS = listOf("quick_add_result_channel", "quick_add_result_channel_v2")

internal fun Context.syncQuickAddNotification(enabled: Boolean) {
    if (enabled && canPostNotifications() && hasPreciseLocationPermission()) {
        showQuickAddNotification()
    } else {
        NotificationManagerCompat.from(this).cancel(QUICK_ADD_NOTIFICATION_ID)
    }
}

internal fun Context.hasPreciseLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

private fun Context.canPostNotifications(): Boolean =
    NotificationManagerCompat.from(this).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

private fun Context.showQuickAddNotification() {
    try {
        NotificationManagerCompat.from(this).notify(QUICK_ADD_NOTIFICATION_ID, buildQuickAddNotification())
    } catch (_: SecurityException) {
        // Notification permission can be revoked after the availability check.
    }
}

private fun Context.buildQuickAddNotification(): Notification {
    ensureQuickAddChannel()
    // Opens a visible window that locates and saves in the foreground: no background location access, and no
    // broadcast trampoline, which Android 12+ does not allow to open windows.
    val intent = Intent(this, QuickAddActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val pendingIntent = PendingIntent.getActivity(
        this,
        0,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    return NotificationCompat.Builder(this, QUICK_ADD_NOTIFICATION_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.notification_title))
        .setContentText(getString(R.string.notification_text))
        .setOngoing(true)
        .setContentIntent(pendingIntent)
        .setSilent(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .build()
}

private fun Context.ensureQuickAddChannel() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
    val manager = getSystemService(NotificationManager::class.java) ?: return
    RETIRED_CHANNEL_IDS.forEach(manager::deleteNotificationChannel)
    val channel = NotificationChannel(
        QUICK_ADD_NOTIFICATION_CHANNEL_ID,
        getString(R.string.notification_channel_name),
        NotificationManager.IMPORTANCE_LOW
    ).apply {
        description = getString(R.string.notification_channel_desc)
        setSound(null, null)
        enableVibration(false)
    }
    manager.createNotificationChannel(channel)
}
