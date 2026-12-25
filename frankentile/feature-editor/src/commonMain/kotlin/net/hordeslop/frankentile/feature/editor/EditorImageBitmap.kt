// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.feature.editor

import androidx.compose.ui.graphics.ImageBitmap

/** Converts raw unpremultiplied RGBA8888 pixel bytes into a GPU-backed Compose [ImageBitmap]. */
expect fun rawRgbaToImageBitmap(width: Int, height: Int, rgba: ByteArray): ImageBitmap
