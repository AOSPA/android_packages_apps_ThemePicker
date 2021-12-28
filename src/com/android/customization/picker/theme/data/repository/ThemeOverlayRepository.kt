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
import android.content.om.OverlayIdentifier
import android.content.om.OverlayInfo
import android.content.om.OverlayManager
import android.content.om.OverlayManagerTransaction
import android.os.Process
import android.provider.Settings
import android.util.Log
import com.android.customization.model.ResourceConstants.THEME_SETTING
import com.android.wallpaper.picker.di.modules.BackgroundDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Singleton
class ThemeOverlayRepository
@Inject
constructor(
    @ApplicationContext private val context: Context,
    @BackgroundDispatcher private val backgroundDispatcher: CoroutineDispatcher,
) {
    private val manager = context.getSystemService(OverlayManager::class.java)
    private val user = Process.myUserHandle()
    private val applyMutex = Mutex()

    fun getOverlays(targets: Map<String, String>): List<OverlayInfo> =
        targets.values.distinct().flatMap { target ->
            manager?.getOverlayInfosForTarget(target, user).orEmpty().filter {
                targets[it.category] == target &&
                    it.isMutable &&
                    !it.isFabricated &&
                    (it.state == OverlayInfo.STATE_DISABLED ||
                        it.state == OverlayInfo.STATE_ENABLED)
            }
        }

    suspend fun apply(targets: Map<String, String>, packages: Map<String, String>): Boolean =
        withContext(backgroundDispatcher) {
            applyMutex.withLock {
                val overlayManager = manager ?: return@withLock false
                try {
                    val before = getOverlays(targets)
                    if (
                        packages.any { (category, pkg) ->
                            before.none { it.category == category && it.packageName == pkg }
                        }
                    ) {
                        return@withLock false
                    }
                    val previous =
                        before.filter { it.isEnabled }.map { it.overlayIdentifier }.toSet()
                    val desired =
                        before
                            .filter { packages[it.category] == it.packageName }
                            .map { it.overlayIdentifier }
                            .toSet()

                    // Apply directly for configurations that use the new theme service.
                    // Keep the legacy theme controller's settings in sync as well.
                    setEnabledOverlays(overlayManager, before, desired)
                    var persisted = false
                    try {
                        persisted = persist(targets.keys, packages)
                    } finally {
                        if (!persisted) {
                            setEnabledOverlays(overlayManager, getOverlays(targets), previous)
                        }
                    }
                    persisted
                } catch (e: Exception) {
                    Log.w(TAG, "Could not apply theme overlays", e)
                    false
                }
            }
        }

    private fun persist(categories: Set<String>, packages: Map<String, String>): Boolean {
        val resolver = context.contentResolver
        val current = Settings.Secure.getString(resolver, THEME_SETTING)
        val settings = JSONObject(current.orEmpty().ifBlank { "{}" })
        if (categories.all { packages[it] == settings.opt(it) }) return true

        categories.forEach { settings.put(it, packages[it]) }
        return Settings.Secure.putString(resolver, THEME_SETTING, settings.toString())
    }

    private fun setEnabledOverlays(
        overlayManager: OverlayManager,
        overlays: List<OverlayInfo>,
        enabled: Set<OverlayIdentifier>,
    ) {
        val changes = overlays.filter { it.isEnabled != (it.overlayIdentifier in enabled) }
        if (changes.isEmpty()) return
        val transaction = OverlayManagerTransaction.Builder()
        changes.forEach {
            transaction.setEnabled(
                it.overlayIdentifier,
                it.overlayIdentifier in enabled,
                user.identifier,
            )
        }
        overlayManager.commit(transaction.build())
    }

    private companion object {
        const val TAG = "ThemeOverlayRepository"
    }
}
