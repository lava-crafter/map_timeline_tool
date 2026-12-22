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

import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

/**
 * Android 13+ also offers the app language in system settings; that choice wins at start. Applying the stored
 * preference there would undo it. Returns the preference that describes the language now in effect.
 */
fun syncLanguagePreferenceAtStart(stored: LanguagePreference): LanguagePreference {
    val system = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        AppCompatDelegate.getApplicationLocales()
    } else {
        LocaleListCompat.getEmptyLocaleList()
    }
    if (system.isEmpty) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || stored != LanguagePreference.FOLLOW_SYSTEM) {
            applyLanguagePreference(stored)
        }
        return stored
    }
    return languagePreferenceForTag(system[0]?.toLanguageTag().orEmpty())
}

internal fun languagePreferenceForTag(tag: String): LanguagePreference {
    val candidates = LanguagePreference.entries.filter { it.localeTag != null }
    return candidates.firstOrNull { it.localeTag.equals(tag, ignoreCase = true) }
        ?: when {
            // e.g. zh-Hant-TW / zh-HK and zh-Hans-CN / zh-SG
            tag.startsWith("zh", ignoreCase = true) ->
                if (Regex("Hant|TW|HK|MO", RegexOption.IGNORE_CASE).containsMatchIn(tag)) LanguagePreference.CHINESE_TRADITIONAL
                else LanguagePreference.CHINESE_SIMPLIFIED
            else -> candidates.firstOrNull { it.localeTag.equals(tag.substringBefore('-'), ignoreCase = true) }
        }
        ?: LanguagePreference.FOLLOW_SYSTEM
}

fun applyLanguagePreference(preference: LanguagePreference) {
    val locales = when (preference) {
        LanguagePreference.FOLLOW_SYSTEM -> LocaleListCompat.getEmptyLocaleList()
        else -> LocaleListCompat.forLanguageTags(preference.localeTag.orEmpty())
    }
    AppCompatDelegate.setApplicationLocales(locales)
}
