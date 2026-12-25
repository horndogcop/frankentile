// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.UploadFormat
import java.awt.GraphicsEnvironment
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import javax.imageio.IIOImage
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.stream.MemoryCacheImageOutputStream

private fun resolveJvmAppDir(): Path {
    val xdg = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
    val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
    val osName = System.getProperty("os.name").orEmpty().lowercase()
    val base = when {
        osName.contains("win") && appData != null -> Paths.get(appData, "FrankenTile")
        xdg != null -> Paths.get(xdg, "frankentile")
        else -> Paths.get(System.getProperty("user.home", "."), ".frankentile")
    }
    Files.createDirectories(base)
    return base
}

private fun writeBytesAtomically(target: Path, bytes: ByteArray) {
    val parent = target.parent ?: resolveJvmAppDir()
    Files.createDirectories(parent)
    val tmp = Files.createTempFile(parent, ".ft-", ".tmp")
    try {
        Files.write(tmp, bytes)
        try {
            Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING)
        }
    } finally {
        Files.deleteIfExists(tmp)
    }
}

private fun applyOwnerOnlyPermissions(path: Path) {
    try {
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"))
    } catch (_: UnsupportedOperationException) {
        // Non-POSIX filesystem (e.g. Windows).
    }
}

internal class JvmImageCodec : ImageCodec {
    override suspend fun decodeMetadata(bytes: ByteArray, fileName: String?): ImageMetadata =
        withContext(Dispatchers.IO) {
            val format = PlatformCodecHelpers.detectUploadFormat(bytes)
            val orientation = if (format == UploadFormat.JPEG) ExifOrientation.parseJpeg(bytes) else 1
            val buffered = readBufferedImage(bytes)
            val swap = orientation in 5..8
            ImageMetadata(
                width = if (swap) buffered.height else buffered.width,
                height = if (swap) buffered.width else buffered.height,
                hasAlpha = buffered.colorModel.hasAlpha(),
                sourceFormat = format,
                fileName = fileName,
            )
        }

    override suspend fun decodeRgba(bytes: ByteArray): RawPixelImage =
        withContext(Dispatchers.IO) {
            val format = PlatformCodecHelpers.detectUploadFormat(bytes)
            val orientation = if (format == UploadFormat.JPEG) ExifOrientation.parseJpeg(bytes) else 1
            val raw = bufferedToRgba(readBufferedImage(bytes))
            ExifOrientation.apply(raw, orientation)
        }

    override suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray =
        withContext(Dispatchers.IO) {
            val safeQuality = quality.coerceIn(1, 100)
            val buffered = rgbaToBuffered(image, flattenForJpeg = format == UploadFormat.JPEG)
            val out = ByteArrayOutputStream()
            when (format) {
                UploadFormat.JPEG -> {
                    val writer = ImageIO.getImageWritersByFormatName("jpeg").asSequence().firstOrNull()
                        ?: error("No JPEG ImageIO writer available.")
                    try {
                        val param = writer.defaultWriteParam.apply {
                            if (canWriteCompressed()) {
                                compressionMode = ImageWriteParam.MODE_EXPLICIT
                                compressionQuality = safeQuality / 100f
                            }
                        }
                        MemoryCacheImageOutputStream(out).use { ios ->
                            writer.output = ios
                            writer.write(null, IIOImage(buffered, null, null), param)
                        }
                    } finally {
                        writer.dispose()
                    }
                }
                UploadFormat.WEBP -> {
                    val webpWriter = ImageIO.getImageWritersByFormatName("webp").asSequence().firstOrNull()
                    if (webpWriter != null) {
                        try {
                            val param = webpWriter.defaultWriteParam.apply {
                                if (canWriteCompressed()) {
                                    compressionMode = ImageWriteParam.MODE_EXPLICIT
                                    compressionQuality = safeQuality / 100f
                                }
                            }
                            MemoryCacheImageOutputStream(out).use { ios ->
                                webpWriter.output = ios
                                webpWriter.write(null, IIOImage(buffered, null, null), param)
                            }
                        } finally {
                            webpWriter.dispose()
                        }
                    } else {
                        // Standard JDK ImageIO lacks a built-in WebP writer; fall back losslessly to PNG.
                        ImageIO.write(buffered, "png", out)
                    }
                }
                UploadFormat.PNG -> ImageIO.write(buffered, "png", out)
            }
            out.toByteArray()
        }

    override suspend fun encodeExport(
        image: RawPixelImage,
        config: ExportConfig,
        sourceFormat: UploadFormat,
    ): ByteArray {
        val target = PlatformCodecHelpers.resolveExportFormat(config, sourceFormat)
        // Fresh BufferedImage encoding omits EXIF/IPTC metadata automatically.
        return encode(image, target, config.quality)
    }

    private fun readBufferedImage(bytes: ByteArray): BufferedImage =
        ByteArrayInputStream(bytes).use { stream ->
            ImageIO.read(stream) ?: error("Unable to decode image bytes via ImageIO.")
        }

    private fun bufferedToRgba(source: BufferedImage): RawPixelImage {
        val w = source.width
        val h = source.height
        val argb = IntArray(w * h)
        source.getRGB(0, 0, w, h, argb, 0, w)
        val rgba = ByteArray(w * h * 4)
        var hasAlpha = false
        for (i in argb.indices) {
            val px = argb[i]
            val a = (px ushr 24) and 0xFF
            if (a < 255) hasAlpha = true
            val o = i * 4
            rgba[o] = ((px ushr 16) and 0xFF).toByte()
            rgba[o + 1] = ((px ushr 8) and 0xFF).toByte()
            rgba[o + 2] = (px and 0xFF).toByte()
            rgba[o + 3] = a.toByte()
        }
        return RawPixelImage(width = w, height = h, rgba = rgba, hasAlpha = hasAlpha)
    }

    private fun rgbaToBuffered(image: RawPixelImage, flattenForJpeg: Boolean): BufferedImage {
        val w = image.width
        val h = image.height
        val type = if (flattenForJpeg) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
        val out = BufferedImage(w, h, type)
        val pixels = IntArray(w * h)
        for (i in pixels.indices) {
            val o = i * 4
            val r = image.rgba[o].toInt() and 0xFF
            val g = image.rgba[o + 1].toInt() and 0xFF
            val b = image.rgba[o + 2].toInt() and 0xFF
            val a = image.rgba[o + 3].toInt() and 0xFF
            pixels[i] = if (flattenForJpeg && a < 255) {
                val alpha = a / 255f
                val rr = (r * alpha + 255f * (1f - alpha)).toInt().coerceIn(0, 255)
                val gg = (g * alpha + 255f * (1f - alpha)).toInt().coerceIn(0, 255)
                val bb = (b * alpha + 255f * (1f - alpha)).toInt().coerceIn(0, 255)
                (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
            } else {
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        out.setRGB(0, 0, w, h, pixels, 0, w)
        return out
    }
}

internal class JvmFileBridge(
    private val exportDirProvider: () -> Path = {
        val home = System.getProperty("user.home", ".")
        Paths.get(home, "Pictures", "FrankenTile")
    },
) : FileBridge {
    override suspend fun saveImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = exportDirProvider()
            Files.createDirectories(dir)
            val safeName = PlatformCodecHelpers.sanitizeFileName(suggestedName)
            var candidate = dir.resolve(safeName)
            if (Files.exists(candidate)) {
                val dot = safeName.lastIndexOf('.')
                val stem = if (dot > 0) safeName.substring(0, dot) else safeName
                val ext = if (dot > 0) safeName.substring(dot) else ""
                var idx = 1
                while (Files.exists(candidate)) {
                    candidate = dir.resolve("${stem}_$idx$ext")
                    idx++
                }
            }
            writeBytesAtomically(candidate, bytes)
            candidate.toAbsolutePath().toString()
        }
    }

    override suspend fun shareImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<Unit> = saveImage(bytes, suggestedName, mimeType).map { }
}

internal class JvmClipboardBridge : ClipboardBridge {
    override suspend fun readImage(): ByteArray? = withContext(Dispatchers.IO) {
        if (GraphicsEnvironment.isHeadless()) return@withContext null
        runCatching {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (!clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)) return@runCatching null
            val awtImage = clipboard.getData(DataFlavor.imageFlavor) as? java.awt.Image ?: return@runCatching null
            val w = awtImage.getWidth(null)
            val h = awtImage.getHeight(null)
            if (w <= 0 || h <= 0) return@runCatching null
            val buffered = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
            val g = buffered.createGraphics()
            try {
                g.drawImage(awtImage, 0, 0, null)
            } finally {
                g.dispose()
            }
            ByteArrayOutputStream().use { out ->
                ImageIO.write(buffered, "png", out)
                out.toByteArray()
            }
        }.getOrNull()
    }

    override suspend fun writeImage(bytes: ByteArray, mimeType: String): Boolean = withContext(Dispatchers.IO) {
        if (GraphicsEnvironment.isHeadless()) return@withContext false
        runCatching {
            val buffered = ByteArrayInputStream(bytes).use { ImageIO.read(it) } ?: return@runCatching false
            val transferable = object : Transferable {
                override fun getTransferDataFlavors(): Array<DataFlavor> = arrayOf(DataFlavor.imageFlavor)
                override fun isDataFlavorSupported(flavor: DataFlavor): Boolean = flavor == DataFlavor.imageFlavor
                override fun getTransferData(flavor: DataFlavor): Any {
                    if (!isDataFlavorSupported(flavor)) throw UnsupportedFlavorException(flavor)
                    return buffered
                }
            }
            Toolkit.getDefaultToolkit().systemClipboard.setContents(transferable, null)
            true
        }.getOrDefault(false)
    }
}

internal class JvmSecureKeyStore(
    private val keyFile: Path = resolveJvmAppDir().resolve("api.key"),
) : SecureKeyStore {
    override suspend fun readApiKey(): String? = withContext(Dispatchers.IO) {
        if (!Files.exists(keyFile)) return@withContext null
        runCatching { Files.readString(keyFile, Charsets.UTF_8).trim().ifEmpty { null } }.getOrNull()
    }

    override suspend fun writeApiKey(key: String) = withContext(Dispatchers.IO) {
        writeBytesAtomically(keyFile, key.trim().toByteArray(Charsets.UTF_8))
        applyOwnerOnlyPermissions(keyFile)
    }

    override suspend fun clearApiKey() = withContext(Dispatchers.IO) {
        Files.deleteIfExists(keyFile)
        Unit
    }
}

internal class JvmBlobStorage(
    private val rootDir: Path = resolveJvmAppDir().resolve("blobs"),
) : BlobStorage {
    init {
        Files.createDirectories(rootDir)
    }

    override suspend fun put(key: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val target = rootDir.resolve(PlatformCodecHelpers.encodeStorageKey(key))
        writeBytesAtomically(target, bytes)
    }

    override suspend fun get(key: String): ByteArray? = withContext(Dispatchers.IO) {
        val target = rootDir.resolve(PlatformCodecHelpers.encodeStorageKey(key))
        if (!Files.isRegularFile(target)) return@withContext null
        Files.readAllBytes(target)
    }

    override suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        val target = rootDir.resolve(PlatformCodecHelpers.encodeStorageKey(key))
        Files.deleteIfExists(target)
        Unit
    }

    override suspend fun keys(prefix: String): List<String> = withContext(Dispatchers.IO) {
        if (!Files.isDirectory(rootDir)) return@withContext emptyList()
        Files.list(rootDir).use { stream ->
            stream
                .filter { Files.isRegularFile(it) }
                .map { it.fileName.toString() }
                .toList()
                .mapNotNull { PlatformCodecHelpers.decodeStorageKey(it) }
                .filter { it.startsWith(prefix) }
                .sorted()
        }
    }

    override suspend fun totalBytes(): Long = withContext(Dispatchers.IO) {
        if (!Files.isDirectory(rootDir)) return@withContext 0L
        Files.list(rootDir).use { stream ->
            stream
                .filter { Files.isRegularFile(it) }
                .mapToLong { Files.size(it) }
                .sum()
        }
    }
}

internal class JvmAtomicTextStore(
    private val rootDir: Path = resolveJvmAppDir().resolve("state"),
) : AtomicTextStore {
    init {
        Files.createDirectories(rootDir)
    }

    private fun resolve(name: String): Path =
        rootDir.resolve(PlatformCodecHelpers.sanitizeFileName(name, fallback = "state.json"))

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        val target = resolve(name)
        if (!Files.isRegularFile(target)) return@withContext null
        Files.readString(target, Charsets.UTF_8)
    }

    override suspend fun write(name: String, content: String) = withContext(Dispatchers.IO) {
        writeBytesAtomically(resolve(name), content.toByteArray(Charsets.UTF_8))
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        Files.deleteIfExists(resolve(name))
        Unit
    }
}

actual fun createPlatformImageCodec(): ImageCodec = JvmImageCodec()
actual fun createPlatformFileBridge(): FileBridge = JvmFileBridge()
actual fun createPlatformClipboardBridge(): ClipboardBridge = JvmClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = JvmSecureKeyStore()
actual fun createPlatformBlobStorage(): BlobStorage = JvmBlobStorage()
actual fun createPlatformAtomicTextStore(): AtomicTextStore = JvmAtomicTextStore()
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = NoOpKeepAwake
actual fun createPlatformClock(): PlatformClock = object : PlatformClock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("JVM")
