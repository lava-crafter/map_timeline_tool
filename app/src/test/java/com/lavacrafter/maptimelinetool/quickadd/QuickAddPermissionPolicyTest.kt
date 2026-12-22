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

import org.junit.Assert.assertEquals
import org.junit.Test

class QuickAddPermissionPolicyTest {
    private fun resolve(permission: Boolean = true, enabled: Boolean = true, precise: Boolean = true, coarse: Boolean = true) =
        resolveQuickAddEnableAction(permission, enabled, precise, coarse)

    @Test
    fun `needs notifications and precise location while in use and nothing more`() {
        assertEquals(QuickAddEnableAction.ENABLE, resolve())
    }

    @Test
    fun `each missing requirement leads to its own step`() {
        assertEquals(QuickAddEnableAction.REQUEST_NOTIFICATION_PERMISSION, resolve(permission = false, enabled = false))
        // Before Android 13 there is no runtime permission, but notifications can still be blocked.
        assertEquals(QuickAddEnableAction.OPEN_SETTINGS_FOR_NOTIFICATIONS, resolve(enabled = false))
        assertEquals(QuickAddEnableAction.REQUEST_FOREGROUND_LOCATION_PERMISSION, resolve(precise = false, coarse = false))
        assertEquals(QuickAddEnableAction.OPEN_SETTINGS_FOR_PRECISE_LOCATION, resolve(precise = false))
    }
}
