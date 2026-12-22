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

package com.lavacrafter.maptimelinetool.quickadd

internal enum class QuickAddEnableAction {
    ENABLE,
    REQUEST_NOTIFICATION_PERMISSION,
    OPEN_SETTINGS_FOR_NOTIFICATIONS,
    REQUEST_FOREGROUND_LOCATION_PERMISSION,
    OPEN_SETTINGS_FOR_PRECISE_LOCATION
}

internal fun resolveQuickAddEnableAction(
    notificationPermissionGranted: Boolean,
    notificationsEnabled: Boolean,
    preciseLocationGranted: Boolean,
    coarseLocationGranted: Boolean
): QuickAddEnableAction {
    return when {
        !notificationPermissionGranted -> QuickAddEnableAction.REQUEST_NOTIFICATION_PERMISSION
        // Granted, or not a runtime permission before Android 13, but blocked for the app in system settings.
        !notificationsEnabled -> QuickAddEnableAction.OPEN_SETTINGS_FOR_NOTIFICATIONS
        !preciseLocationGranted && !coarseLocationGranted -> QuickAddEnableAction.REQUEST_FOREGROUND_LOCATION_PERMISSION
        !preciseLocationGranted -> QuickAddEnableAction.OPEN_SETTINGS_FOR_PRECISE_LOCATION
        else -> QuickAddEnableAction.ENABLE
    }
}
