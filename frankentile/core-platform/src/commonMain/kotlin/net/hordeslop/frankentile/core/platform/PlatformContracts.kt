// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.UploadFormat

data class RawPixelImage(
    val width: Int,
    val height: Int,
    val rgba: ByteArray,
    val hasAlpha: Boolean,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RawPixelImage) return false
        return width == other.width && height == other.height && hasAlpha == other.hasAlpha && rgba.contentEquals(other.rgba)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + hasAlpha.hashCode()
        result = 31 * result + rgba.contentHashCode()
        return result
    }
}

/**
 * Native codec bridge. EXIF orientation normalization executes solely inside platform actuals
 * before returning pixel buffers to :core-imaging.
 */
interface ImageCodec {
    suspend fun decodeMetadata(bytes: ByteArray, fileName: String? = null): ImageMetadata
    suspend fun decodeRgba(bytes: ByteArray): RawPixelImage
    suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray
    suspend fun encodeExport(image: RawPixelImage, config: ExportConfig, sourceFormat: UploadFormat): ByteArray
}

interface FileBridge {
    suspend fun saveImage(bytes: ByteArray, suggestedName: String, mimeType: String): Result<String>
    suspend fun shareImage(bytes: ByteArray, suggestedName: String, mimeType: String): Result<Unit>
}

interface ClipboardBridge {
    suspend fun readImage(): ByteArray?
    suspend fun writeImage(bytes: ByteArray, mimeType: String): Boolean
}

interface SecureKeyStore {
    suspend fun readApiKey(): String?
    suspend fun writeApiKey(key: String)
    suspend fun clearApiKey()
}

interface BlobStorage {
    suspend fun put(key: String, bytes: ByteArray)
    suspend fun get(key: String): ByteArray?
    suspend fun delete(key: String)
    suspend fun keys(prefix: String = ""): List<String>
    suspend fun totalBytes(): Long
}

interface AtomicTextStore {
    suspend fun read(name: String): String?
    suspend fun write(name: String, content: String)
    suspend fun delete(name: String)
}

interface BackgroundGuard {
    fun beginActiveJob(jobTitle: String, progressFraction: Float)
    fun updateProgress(progressFraction: Float, subtitle: String)
    fun endActiveJob()
}

interface KeepAwake {
    fun setEnabled(enabled: Boolean)
}

interface PlatformClock {
    fun nowEpochMillis(): Long
    fun nowEpochSeconds(): Long = nowEpochMillis() / 1_000L
}

interface PlatformLogger {
    fun debug(tag: String, message: String)
    fun warn(tag: String, message: String)
    fun error(tag: String, message: String, throwable: Throwable? = null)
}

expect fun createPlatformImageCodec(): ImageCodec
expect fun createPlatformFileBridge(): FileBridge
expect fun createPlatformClipboardBridge(): ClipboardBridge
expect fun createPlatformSecureKeyStore(): SecureKeyStore
expect fun createPlatformBlobStorage(): BlobStorage
expect fun createPlatformAtomicTextStore(): AtomicTextStore
expect fun createPlatformBackgroundGuard(): BackgroundGuard
expect fun createPlatformKeepAwake(): KeepAwake
expect fun createPlatformClock(): PlatformClock
expect fun createPlatformLogger(): PlatformLogger
