/*
 * SPDX-FileCopyrightText: Paranoid Android
 * SPDX-License-Identifier: Apache-2.0
 */

package com.android.customization.picker.icon.shared.model

import android.stats.style.StyleEnums.APP_ICON_STYLE_UNSPECIFIED

/**
 * An installed icon pack, offered alongside the built-in icon styles.
 *
 * Packs are named by the app they come from rather than by a string resource, so [nameResId] is
 * unset and the label is carried as the style's own value.
 */
data class IconPackStyle(val packageName: String, val label: String) : IconStyle {
    override val nameResId = 0

    override val loggingId = APP_ICON_STYLE_UNSPECIFIED
}
