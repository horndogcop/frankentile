// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.testing

import net.hordeslop.frankentile.core.platform.AtomicTextStore
import net.hordeslop.frankentile.core.platform.BackgroundGuard
import net.hordeslop.frankentile.core.platform.BlobStorage
import net.hordeslop.frankentile.core.platform.KeepAwake
import net.hordeslop.frankentile.core.platform.PlatformClock
import net.hordeslop.frankentile.core.platform.RawPixelImage
import net.hordeslop.frankentile.core.platform.SecureKeyStore

/**
 * Shared test doubles for functional tests introduced in Stages 2–5.
 * No placeholder tests are included during Stage 1.
 */
class FakeClock(var currentEpochMillis: Long = 1_798_178_207_000L) : PlatformClock {
    override fun nowEpochMillis(): Long = currentEpochMillis
    fun advanceByMillis(deltaMs: Long) {
        currentEpochMillis += deltaMs
    }
}

class FakeSecureKeyStore(private var storedKey: String? = null) : SecureKeyStore {
    override suspend fun readApiKey(): String? = storedKey
    override suspend fun writeApiKey(key: String) {
        storedKey = key
    }
    override suspend fun clearApiKey() {
        storedKey = null
    }
}

class FakeBlobStorage : BlobStorage {
    private val map = linkedMapOf<String, ByteArray>()

    override suspend fun put(key: String, bytes: ByteArray) {
        map[key] = bytes.copyOf()
    }

    override suspend fun get(key: String): ByteArray? = map[key]?.copyOf()

    override suspend fun delete(key: String) {
        map.remove(key)
    }

    override suspend fun keys(prefix: String): List<String> =
        map.keys.filter { it.startsWith(prefix) }

    override suspend fun totalBytes(): Long = map.values.sumOf { it.size.toLong() }
}

class FakeAtomicTextStore(initial: Map<String, String> = emptyMap()) : AtomicTextStore {
    private val files = linkedMapOf<String, String>().apply { putAll(initial) }

    override suspend fun read(name: String): String? = files[name]

    override suspend fun write(name: String, content: String) {
        files[name] = content
    }

    override suspend fun delete(name: String) {
        files.remove(name)
    }
}

class FakeBackgroundGuard : BackgroundGuard {
    var activeJobCount: Int = 0
        private set
    var lastProgress: Float = 0f
        private set

    override fun beginActiveJob(jobTitle: String, progressFraction: Float) {
        activeJobCount++
        lastProgress = progressFraction
    }

    override fun updateProgress(progressFraction: Float, subtitle: String) {
        lastProgress = progressFraction
    }

    override fun endActiveJob() {
        activeJobCount = (activeJobCount - 1).coerceAtLeast(0)
    }
}

class FakeKeepAwake : KeepAwake {
    var enabled: Boolean = false
        private set

    override fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
    }
}

object SyntheticPixelFixtures {
    fun solidRgba(
        width: Int,
        height: Int,
        r: Int,
        g: Int,
        b: Int,
        a: Int = 255,
    ): RawPixelImage {
        val bytes = ByteArray(width * height * 4)
        var i = 0
        while (i < bytes.size) {
            bytes[i] = r.toByte()
            bytes[i + 1] = g.toByte()
            bytes[i + 2] = b.toByte()
            bytes[i + 3] = a.toByte()
            i += 4
        }
        return RawPixelImage(width = width, height = height, rgba = bytes, hasAlpha = a < 255)
    }
}

object PixelAssertions {
    fun pixelAt(image: RawPixelImage, x: Int, y: Int): IntArray {
        val o = (y * image.width + x) * 4
        return intArrayOf(
            image.rgba[o].toInt() and 0xFF,
            image.rgba[o + 1].toInt() and 0xFF,
            image.rgba[o + 2].toInt() and 0xFF,
            image.rgba[o + 3].toInt() and 0xFF,
        )
    }

    fun meanAbsoluteDelta(a: RawPixelImage, b: RawPixelImage): Double {
        require(a.width == b.width && a.height == b.height) {
            "Image dimensions differ: ${a.width}x${a.height} vs ${b.width}x${b.height}"
        }
        var sum = 0L
        for (i in a.rgba.indices) {
            val av = a.rgba[i].toInt() and 0xFF
            val bv = b.rgba[i].toInt() and 0xFF
            sum += kotlin.math.abs(av - bv)
        }
        return sum.toDouble() / a.rgba.size.toDouble()
    }

    fun maxRgbDeltaAcrossColumnBoundary(image: RawPixelImage, boundaryX: Int): Int {
        var maxDelta = 0
        for (y in 0 until image.height) {
            val left = pixelAt(image, boundaryX - 1, y)
            val right = pixelAt(image, boundaryX, y)
            for (c in 0 until 3) {
                val delta = kotlin.math.abs(left[c] - right[c])
                if (delta > maxDelta) maxDelta = delta
            }
        }
        return maxDelta
    }
}

