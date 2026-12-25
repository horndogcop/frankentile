// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.imaging

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Shared pure-Kotlin RGBA pixel and color-space helpers reused across :core-imaging.
 * Avoids duplicating sRGB transfer math, index clamping, and mirroring logic.
 */
internal object PixelOps {
    private const val SRGB_LINEAR_THRESHOLD = 0.04045
    private const val LINEAR_SRGB_THRESHOLD = 0.0031308
    private const val BYTE_SCALE = 255.0

    private val srgbToLinearLut: FloatArray = FloatArray(256) { i ->
        val c = i / BYTE_SCALE
        val linear = if (c <= SRGB_LINEAR_THRESHOLD) {
            c / 12.92
        } else {
            ((c + 0.055) / 1.055).pow(2.4)
        }
        linear.toFloat()
    }

    fun offset(x: Int, y: Int, width: Int): Int = (y * width + x) * 4

    fun byteToInt(value: Byte): Int = value.toInt() and 0xFF

    fun clampByte(value: Float): Byte =
        (value.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255).toByte()

    fun clampIntToByte(value: Int): Byte = value.coerceIn(0, 255).toByte()

    fun srgbToLinear(byteValue: Byte): Float = srgbToLinearLut[byteToInt(byteValue)]

    private const val LINEAR_LUT_SIZE = 4096

    private val linearToSrgbLut: ByteArray = ByteArray(LINEAR_LUT_SIZE + 1) { i ->
        val c = i.toDouble() / LINEAR_LUT_SIZE.toDouble()
        val srgb = if (c <= LINEAR_SRGB_THRESHOLD) {
            c * 12.92
        } else {
            1.055 * c.pow(1.0 / 2.4) - 0.055
        }
        clampByte(srgb.toFloat())
    }

    fun linearToSrgb(linearValue: Float): Byte {
        val idx = (linearValue.coerceIn(0f, 1f) * LINEAR_LUT_SIZE).roundToInt()
        return linearToSrgbLut[idx]
    }

    /** Reflects an out-of-bounds index cleanly into [0, size - 1] without repeating the edge pixel. */
    fun mirrorIndex(index: Int, size: Int): Int {
        if (size <= 1) return 0
        var idx = index
        while (idx < 0 || idx >= size) {
            idx = if (idx < 0) -idx - 1 else (2 * size - 1) - idx
        }
        return idx
    }

    fun ceilToMultiple(value: Int, multiple: Int): Int {
        require(multiple > 0) { "multiple must be positive" }
        if (value <= 0) return 0
        val remainder = value % multiple
        return if (remainder == 0) value else value + (multiple - remainder)
    }

    fun ceilDiv(numerator: Int, denominator: Int): Int {
        require(denominator > 0) { "denominator must be positive" }
        if (numerator <= 0) return 0
        return (numerator + denominator - 1) / denominator
    }
}
