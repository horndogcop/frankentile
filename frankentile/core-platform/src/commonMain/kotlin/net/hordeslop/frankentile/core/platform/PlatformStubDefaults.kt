// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.UploadFormat

/**
 * Shared Stage 1 stub implementations so platform actuals stay DRY until Stage 4 wires
 * native codecs, pickers, clipboards, key stores, blob storage, and lifecycle guards.
 */
internal fun stage1Stub(platform: String, component: String): Nothing =
    throw NotImplementedError("$platform $component is scheduled for Stage 4.")

internal class StubImageCodec(private val platform: String) : ImageCodec {
    override suspend fun decodeMetadata(bytes: ByteArray, fileName: String?): ImageMetadata =
        stage1Stub(platform, "ImageCodec.decodeMetadata")

    override suspend fun decodeRgba(bytes: ByteArray): RawPixelImage =
        stage1Stub(platform, "ImageCodec.decodeRgba")

    override suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray =
        stage1Stub(platform, "ImageCodec.encode")

    override suspend fun encodeExport(image: RawPixelImage, config: ExportConfig, sourceFormat: UploadFormat): ByteArray =
        stage1Stub(platform, "ImageCodec.encodeExport")
}

internal class StubFileBridge(private val platform: String) : FileBridge {
    override suspend fun saveImage(bytes: ByteArray, suggestedName: String, mimeType: String): Result<String> =
        Result.failure(NotImplementedError("$platform FileBridge.saveImage is scheduled for Stage 4."))

    override suspend fun shareImage(bytes: ByteArray, suggestedName: String, mimeType: String): Result<Unit> =
        Result.failure(NotImplementedError("$platform FileBridge.shareImage is scheduled for Stage 4."))
}

internal class StubClipboardBridge : ClipboardBridge {
    override suspend fun readImage(): ByteArray? = null
    override suspend fun writeImage(bytes: ByteArray, mimeType: String): Boolean = false
}

internal class StubSecureKeyStore(private val platform: String) : SecureKeyStore {
    override suspend fun readApiKey(): String? = null
    override suspend fun writeApiKey(key: String) = stage1Stub(platform, "SecureKeyStore.writeApiKey")
    override suspend fun clearApiKey() = stage1Stub(platform, "SecureKeyStore.clearApiKey")
}

internal class StubBlobStorage(private val platform: String) : BlobStorage {
    override suspend fun put(key: String, bytes: ByteArray) = stage1Stub(platform, "BlobStorage.put")
    override suspend fun get(key: String): ByteArray? = null
    override suspend fun delete(key: String) = stage1Stub(platform, "BlobStorage.delete")
    override suspend fun keys(prefix: String): List<String> = emptyList()
    override suspend fun totalBytes(): Long = 0L
}

internal class StubAtomicTextStore(private val platform: String) : AtomicTextStore {
    override suspend fun read(name: String): String? = null
    override suspend fun write(name: String, content: String) = stage1Stub(platform, "AtomicTextStore.write")
    override suspend fun delete(name: String) = stage1Stub(platform, "AtomicTextStore.delete")
}

internal object NoOpBackgroundGuard : BackgroundGuard {
    override fun beginActiveJob(jobTitle: String, progressFraction: Float) = Unit
    override fun updateProgress(progressFraction: Float, subtitle: String) = Unit
    override fun endActiveJob() = Unit
}

internal object NoOpKeepAwake : KeepAwake {
    override fun setEnabled(enabled: Boolean) = Unit
}

internal object StubClock : PlatformClock {
    override fun nowEpochMillis(): Long = 0L
}

internal class SimpleLogger(private val platform: String) : PlatformLogger {
    override fun debug(tag: String, message: String) = println("[$platform][D][$tag] $message")
    override fun warn(tag: String, message: String) = println("[$platform][W][$tag] $message")
    override fun error(tag: String, message: String, throwable: Throwable?) {
        println("[$platform][E][$tag] $message ${throwable?.message.orEmpty()}")
    }
}
