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

import org.junit.Assert.assertEquals
import org.junit.Test

class LocaleUtilsTest {
    @Test
    fun `system language tags map to the in-app choice`() {
        mapOf(
            "en" to LanguagePreference.ENGLISH,
            "en-GB" to LanguagePreference.ENGLISH,
            "zh-CN" to LanguagePreference.CHINESE_SIMPLIFIED,
            "zh-Hans-CN" to LanguagePreference.CHINESE_SIMPLIFIED,
            "zh-Hant-TW" to LanguagePreference.CHINESE_TRADITIONAL,
            "zh-HK" to LanguagePreference.CHINESE_TRADITIONAL,
            "ja-JP" to LanguagePreference.JAPANESE,
            "de" to LanguagePreference.FOLLOW_SYSTEM,
            "" to LanguagePreference.FOLLOW_SYSTEM
        ).forEach { (tag, expected) -> assertEquals(tag, expected, languagePreferenceForTag(tag)) }
    }
}
