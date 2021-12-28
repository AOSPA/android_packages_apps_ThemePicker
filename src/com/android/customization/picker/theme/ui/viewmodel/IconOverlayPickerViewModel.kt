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

package com.android.customization.picker.theme.ui.viewmodel

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.Toast
import com.android.customization.picker.theme.data.repository.IconOverlayPickerRepository
import com.android.customization.picker.theme.data.repository.IconOverlayPickerRepository.Catalog
import com.android.customization.picker.theme.data.repository.IconOverlayPickerRepository.Option
import com.android.themepicker.R
import com.android.wallpaper.picker.common.text.ui.viewmodel.Text
import com.android.wallpaper.picker.option.ui.viewmodel.OptionItemViewModel2
import dagger.assisted.Assisted
import dagger.assisted.AssistedFactory
import dagger.assisted.AssistedInject
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ViewModelScoped
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onSubscription
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update

class IconOverlayPickerViewModel
@AssistedInject
constructor(
    @ApplicationContext private val context: Context,
    private val repository: IconOverlayPickerRepository,
    @Assisted private val viewModelScope: CoroutineScope,
) {
    private val options = MutableStateFlow<Catalog?>(null)
    private val catalog =
        options
            .onSubscription { options.value = repository.loadOptions() }
            .filterNotNull()
            .shareIn(viewModelScope, SharingStarted.Lazily, 1)
    private val pending = MutableStateFlow<Option?>(null)

    val isAvailable = catalog.map { it.options.size > 1 }.distinctUntilChanged()
    val appliedOption = catalog.map { it.applied }.distinctUntilChanged()
    val previewOption =
        combine(catalog, pending) { current, preview ->
                preview ?: current.applied ?: current.options.firstOrNull()
            }
            .filterNotNull()

    val items: Flow<List<OptionItemViewModel2<() -> Drawable?>>> =
        catalog
            .distinctUntilChanged { previous, current -> previous.options == current.options }
            .map { initial ->
                initial.options.map { option ->
                    val selected =
                        combine(catalog, pending) { current, preview ->
                                option.packages == (preview?.packages ?: current.enabledPackages)
                            }
                            .stateIn(
                                viewModelScope,
                                SharingStarted.WhileSubscribed(),
                                option.packages == initial.enabledPackages,
                            )
                    OptionItemViewModel2(
                        key = MutableStateFlow(option.key),
                        payload = option.thumbnail,
                        text = Text.Loaded(option.label),
                        isSelected = selected,
                        onClicked = selected.map { if (it) null else ({ pending.value = option }) },
                    )
                }
            }
            .shareIn(viewModelScope, SharingStarted.Lazily, 1)

    val onApply: Flow<(suspend () -> Boolean)?> =
        combine(catalog, pending) { current, selection ->
            if (selection == null || selection.packages == current.enabledPackages) {
                null
            } else {
                {
                    val applied = repository.apply(selection)
                    if (applied) {
                        options.update { it?.copy(enabledPackages = selection.packages) }
                    } else {
                        Toast.makeText(
                                context,
                                R.string.icon_overlay_apply_error,
                                Toast.LENGTH_SHORT,
                            )
                            .show()
                    }
                    applied
                }
            }
        }

    fun resetPreview() {
        pending.value = null
    }

    @ViewModelScoped
    @AssistedFactory
    interface Factory {
        fun create(viewModelScope: CoroutineScope): IconOverlayPickerViewModel
    }
}
