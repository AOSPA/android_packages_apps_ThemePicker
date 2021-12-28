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

package com.android.customization.picker.theme.ui.binder

import android.graphics.drawable.Drawable
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.graphics.drawable.DrawableCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.customization.picker.common.ui.view.SingleRowListItemSpacing
import com.android.customization.picker.theme.ui.viewmodel.IconOverlayPickerViewModel
import com.android.themepicker.R
import com.android.wallpaper.picker.customization.ui.binder.ColorUpdateBinder
import com.android.wallpaper.picker.customization.ui.viewmodel.ColorUpdateViewModel
import com.android.wallpaper.picker.option.ui.adapter.OptionItemAdapter2
import java.lang.ref.WeakReference
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

object IconOverlayFloatingSheetBinder {
    fun bindEntry(
        view: View,
        picker: IconOverlayPickerViewModel,
        onClick: Flow<(() -> Unit)?>,
        colorUpdateViewModel: ColorUpdateViewModel,
        isOnMainScreen: () -> Boolean,
        lifecycleOwner: LifecycleOwner,
    ) {
        val icon = view.requireViewById<ImageView>(R.id.option_entry_icon)
        val description = view.requireViewById<TextView>(R.id.option_entry_description)
        ColorUpdateBinder.bind(
            setColor = icon::setColorFilter,
            color = colorUpdateViewModel.colorOnSurfaceVariant,
            shouldAnimate = isOnMainScreen,
            lifecycleOwner = lifecycleOwner,
        )

        lifecycleOwner.lifecycleScope.launch {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    onClick.collect { action ->
                        view.setOnClickListener(
                            action?.let { callback -> View.OnClickListener { callback() } }
                        )
                    }
                }
                launch {
                    picker.appliedOption.collect { option ->
                        icon.setImageDrawable(option?.thumbnail?.invoke())
                        description.text = option?.label
                    }
                }
            }
        }
    }

    fun bind(
        view: View,
        picker: IconOverlayPickerViewModel,
        isActive: () -> Boolean,
        colorUpdateViewModel: ColorUpdateViewModel,
        lifecycleOwner: LifecycleOwner,
        backgroundDispatcher: CoroutineDispatcher,
    ) {
        val container = view.requireViewById<View>(R.id.floating_sheet_content_container)
        ColorUpdateBinder.bind(
            setColor = { DrawableCompat.setTint(DrawableCompat.wrap(container.background), it) },
            color = colorUpdateViewModel.colorSurfaceBright,
            shouldAnimate = isActive,
            lifecycleOwner = lifecycleOwner,
        )
        val preview = view.requireViewById<LinearLayout>(R.id.icon_overlay_preview)
        var previewColor: Int? = null
        ColorUpdateBinder.bind(
            setColor = { color ->
                previewColor = color
                for (index in 0 until preview.childCount) {
                    (preview.getChildAt(index) as ImageView).setColorFilter(color)
                }
            },
            color = colorUpdateViewModel.colorOnSurface,
            shouldAnimate = isActive,
            lifecycleOwner = lifecycleOwner,
        )

        val adapter =
            OptionItemAdapter2<() -> Drawable?>(
                layoutResourceId = R.layout.icon_overlay_option,
                lifecycleOwner = lifecycleOwner,
                backgroundDispatcher = backgroundDispatcher,
                bindPayload = { item, thumbnail ->
                    item
                        .requireViewById<ImageView>(R.id.icon_overlay_option_sample)
                        .setImageDrawable(thumbnail())
                    null
                },
                colorUpdateViewModel = WeakReference(colorUpdateViewModel),
                shouldAnimateColor = isActive,
            )
        val list = view.requireViewById<RecyclerView>(R.id.icon_overlay_options)
        val layoutManager = LinearLayoutManager(view.context, RecyclerView.HORIZONTAL, false)
        list.layoutManager = layoutManager
        list.adapter = adapter
        list.addItemDecoration(
            SingleRowListItemSpacing(
                edgeItemSpacePx =
                    view.resources.getDimensionPixelSize(
                        R.dimen.floating_sheet_content_horizontal_padding
                    ),
                itemHorizontalSpacePx =
                    view.resources.getDimensionPixelSize(
                        R.dimen.floating_sheet_grid_list_item_horizontal_space
                    ),
            )
        )

        lifecycleOwner.lifecycleScope.launch {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    picker.previewOption.collect { option ->
                        val images = option.preview.take(6).mapNotNull { it() }
                        val size =
                            view.resources.getDimensionPixelSize(R.dimen.icon_overlay_preview_size)
                        val padding =
                            view.resources.getDimensionPixelSize(
                                R.dimen.icon_overlay_preview_padding
                            )
                        preview.removeAllViews()
                        for (drawable in images) {
                            preview.addView(
                                ImageView(view.context).apply {
                                    layoutParams = LinearLayout.LayoutParams(0, size, 1f)
                                    scaleType = ImageView.ScaleType.FIT_CENTER
                                    setPadding(padding, padding, padding, padding)
                                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                                    setImageDrawable(drawable)
                                    previewColor?.let { setColorFilter(it) }
                                }
                            )
                        }
                    }
                }
                launch {
                    picker.items.collect { options ->
                        adapter.setItems(options) {
                            val selected = options.indexOfFirst { it.isSelected.value }
                            if (
                                selected >= 0 && layoutManager.findViewByPosition(selected) == null
                            ) {
                                layoutManager.scrollToPosition(selected)
                            }
                        }
                    }
                }
            }
        }
    }
}
