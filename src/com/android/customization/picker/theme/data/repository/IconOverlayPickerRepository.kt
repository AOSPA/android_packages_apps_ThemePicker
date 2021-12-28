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

package com.android.customization.picker.theme.data.repository

import android.content.Context
import android.content.om.OverlayInfo
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.drawable.Drawable
import android.util.Log
import com.android.customization.model.ResourceConstants.ANDROID_PACKAGE
import com.android.customization.model.ResourceConstants.ICONS_FOR_PREVIEW
import com.android.customization.model.ResourceConstants.OVERLAY_CATEGORY_ICON_ANDROID
import com.android.customization.model.ResourceConstants.OVERLAY_CATEGORY_ICON_SETTINGS
import com.android.customization.model.ResourceConstants.OVERLAY_CATEGORY_ICON_SYSUI
import com.android.customization.model.ResourceConstants.SETTINGS_PACKAGE
import com.android.customization.model.ResourceConstants.SYSUI_PACKAGE
import com.android.themepicker.R
import com.android.wallpaper.picker.di.modules.BackgroundDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.text.Collator
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

@Singleton
class IconOverlayPickerRepository
@Inject
constructor(
    @ApplicationContext private val context: Context,
    @BackgroundDispatcher private val backgroundDispatcher: CoroutineDispatcher,
    private val themeOverlays: ThemeOverlayRepository,
) {
    data class Option(
        val packages: Map<String, String>,
        val label: String,
        val thumbnail: () -> Drawable?,
        val preview: List<() -> Drawable?>,
    ) {
        val key = packages.values.joinToString()
    }

    data class Catalog(val options: List<Option>, val enabledPackages: Map<String, String>) {
        val applied = options.firstOrNull { it.packages == enabledPackages }
    }

    private val packageManager = context.packageManager
    private val systemResources = Resources.getSystem()

    suspend fun loadOptions(): Catalog =
        withContext(backgroundDispatcher) {
            val overlays =
                runCatching { themeOverlays.getOverlays(TARGETS) }
                    .onFailure { Log.w(TAG, "Could not load icon pack overlays", it) }
                    .getOrDefault(emptyList())
            if (overlays.isEmpty()) return@withContext Catalog(emptyList(), emptyMap())
            val options = loadIconPacks(overlays)
            val collator = Collator.getInstance(context.resources.configuration.locales[0])
            Catalog(
                options.take(1) +
                    options.drop(1).sortedWith { a, b -> collator.compare(a.label, b.label) },
                overlays.filter { it.isEnabled }.packagesByCategory(),
            )
        }

    suspend fun apply(option: Option): Boolean = themeOverlays.apply(TARGETS, option.packages)

    private fun loadIconPacks(overlays: List<OverlayInfo>): List<Option> {
        val defaults = loadPreviewIcons(ANDROID_PACKAGE, systemResources)
        val defaultPack =
            iconPack(emptyMap(), context.getString(R.string.default_theme_title), defaults)
        val packs =
            overlays
                .groupBy { it.packageName.substringBeforeLast('.') }
                .values
                .mapNotNull { group ->
                    val packages = group.packagesByCategory()
                    // The platform, Settings, and SystemUI APKs make up one pack.
                    if (group.size != TARGETS.size || packages.keys != TARGETS.keys)
                        return@mapNotNull null

                    val framework = packages.getValue(OVERLAY_CATEGORY_ICON_ANDROID)
                    val sysui = packages.getValue(OVERLAY_CATEGORY_ICON_SYSUI)
                    val label = loadLabel(framework) ?: return@mapNotNull null
                    val frameworkIcons = loadPreviewIcons(framework)
                    val sysuiIcons = loadPreviewIcons(sysui)
                    iconPack(packages, label, defaults + sysuiIcons + frameworkIcons)
                }
        return listOf(defaultPack) + packs
    }

    private fun List<OverlayInfo>.packagesByCategory(): Map<String, String> =
        mapNotNull { overlay -> overlay.category?.let { it to overlay.packageName } }.toMap()

    private fun iconPack(
        packages: Map<String, String>,
        label: String,
        icons: Map<String, Drawable.ConstantState>,
    ): Option {
        val preview =
            ICONS_FOR_PREVIEW.mapNotNull { icons[it] }
                .map { state -> { state.newDrawable().mutate() } }
        return Option(packages, label, { preview.firstOrNull()?.invoke() }, preview)
    }

    private fun loadPreviewIcons(
        packageName: String,
        resources: Resources? = loadResources(packageName),
    ): Map<String, Drawable.ConstantState> {
        if (resources == null) return emptyMap()
        return ICONS_FOR_PREVIEW.mapNotNull { name ->
                val id = resources.getIdentifier(name, "drawable", packageName)
                val state =
                    if (id != 0) {
                        try {
                            resources.getDrawable(id, null).constantState
                        } catch (e: Resources.NotFoundException) {
                            Log.w(TAG, "Could not load preview icon $name from $packageName", e)
                            null
                        }
                    } else null
                state?.let { name to it }
            }
            .toMap()
    }

    private fun loadResources(packageName: String): Resources? =
        try {
            packageManager.getResourcesForApplication(packageName)
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private fun loadLabel(packageName: String): String? =
        try {
            packageManager.getApplicationInfo(packageName, 0).loadLabel(packageManager).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            null
        }

    private companion object {
        const val TAG = "IconOverlayPicker"
        val TARGETS =
            mapOf(
                OVERLAY_CATEGORY_ICON_ANDROID to ANDROID_PACKAGE,
                OVERLAY_CATEGORY_ICON_SETTINGS to SETTINGS_PACKAGE,
                OVERLAY_CATEGORY_ICON_SYSUI to SYSUI_PACKAGE,
            )
    }
}
