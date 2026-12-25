// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.testing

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
