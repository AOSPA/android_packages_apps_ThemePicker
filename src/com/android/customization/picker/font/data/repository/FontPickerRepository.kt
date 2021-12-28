/*
 * Copyright (C) 2026 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.android.customization.picker.font.data.repository

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Typeface
import android.util.Log
import com.android.customization.model.ResourceConstants.ANDROID_PACKAGE
import com.android.customization.model.ResourceConstants.CONFIG_BODY_FONT_FAMILY
import com.android.customization.model.ResourceConstants.CONFIG_HEADLINE_FONT_FAMILY
import com.android.customization.model.ResourceConstants.OVERLAY_CATEGORY_FONT
import com.android.customization.picker.theme.data.repository.ThemeOverlayRepository
import com.android.themepicker.R
import com.android.wallpaper.picker.di.modules.BackgroundDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Collator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class FontPickerRepository
@Inject
constructor(
    @ApplicationContext private val context: Context,
    @BackgroundDispatcher private val backgroundDispatcher: CoroutineDispatcher,
    private val themeOverlays: ThemeOverlayRepository,
) {
    data class FontOption(
        val packageName: String?,
        val label: String,
        val headline: Typeface,
        val body: Typeface,
    )

    data class FontOptions(val options: List<FontOption>, val appliedPackage: String?) {
        val appliedFont =
            options.firstOrNull { it.packageName == appliedPackage } ?: options.first()
    }

    private val packageManager = context.packageManager
    private val targets = mapOf(OVERLAY_CATEGORY_FONT to ANDROID_PACKAGE)

    suspend fun loadOptions(): FontOptions =
        withContext(backgroundDispatcher) {
            val overlays =
                runCatching { themeOverlays.getOverlays(targets) }
                    .onFailure { Log.w(TAG, "Could not load font overlays", it) }
                    .getOrDefault(emptyList())
            val systemFonts = Typeface.getSystemFontMap()
            val collator = Collator.getInstance(context.resources.configuration.locales[0])
            val fonts =
                overlays
                    .mapNotNull { loadFont(it.packageName, systemFonts) }
                    .sortedWith { a, b -> collator.compare(a.label, b.label) }
            // The ROM's default headline and body use the platform sans-serif family.
            val defaultFont =
                FontOption(
                    packageName = null,
                    label = context.getString(R.string.default_theme_title),
                    headline = Typeface.DEFAULT,
                    body = Typeface.DEFAULT,
                )
            FontOptions(
                listOf(defaultFont) + fonts,
                overlays.lastOrNull { it.isEnabled }?.packageName,
            )
        }

    suspend fun apply(font: FontOption): Boolean =
        themeOverlays.apply(
            targets,
            font.packageName?.let { mapOf(OVERLAY_CATEGORY_FONT to it) }.orEmpty(),
        )

    private fun loadFont(packageName: String, systemFonts: Map<String, Typeface>): FontOption? {
        try {
            val appInfo =
                packageManager.getApplicationInfo(packageName, PackageManager.GET_META_DATA)
            if (!appInfo.isSystemApp) return null
            val requiredFamilies = appInfo.metaData?.getString(REQUIRED_SYSTEM_FONTS)
            if (
                requiredFamilies != null &&
                    requiredFamilies.split(',').any { it.trim() !in systemFonts }
            ) {
                Log.w(TAG, "Skipping font overlay with missing font families: $packageName")
                return null
            }
            val resources = packageManager.getResourcesForApplication(appInfo)
            val headline =
                resources.getString(
                    resources.getIdentifier(CONFIG_HEADLINE_FONT_FAMILY, "string", packageName)
                )
            val body =
                resources.getString(
                    resources.getIdentifier(CONFIG_BODY_FONT_FAMILY, "string", packageName)
                )
            return FontOption(
                packageName,
                appInfo.loadLabel(packageManager).toString(),
                systemFonts[headline] ?: return null,
                systemFonts[body] ?: return null,
            )
        } catch (e: PackageManager.NameNotFoundException) {
            Log.w(TAG, "Font overlay package not found: $packageName", e)
        } catch (e: Resources.NotFoundException) {
            Log.w(TAG, "Font overlay has missing resources: $packageName", e)
        }
        return null
    }

    companion object {
        private const val TAG = "FontPickerRepository"
        private const val REQUIRED_SYSTEM_FONTS =
            "android.theme.customization.REQUIRED_SYSTEM_FONTS"
    }
}
