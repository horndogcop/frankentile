// SPDX-License-Identifier: Apache-2.0 OR Unlicense

@file:OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)

package net.hordeslop.frankentile.core.platform

import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.UploadFormat
import platform.CoreFoundation.CFDictionaryAddValue
import platform.CoreFoundation.CFDictionaryCreateMutable
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFBooleanTrue
import platform.CoreGraphics.CGBitmapContextCreate
import platform.CoreGraphics.CGBitmapContextCreateImage
import platform.CoreGraphics.CGColorSpaceCreateDeviceRGB
import platform.CoreGraphics.CGColorSpaceRelease
import platform.CoreGraphics.CGContextDrawImage
import platform.CoreGraphics.CGContextRelease
import platform.CoreGraphics.CGImageAlphaInfo
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGRectMake
import platform.CoreGraphics.kCGBitmapByteOrder32Big
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSString
import platform.Foundation.NSUTF8StringEncoding
import platform.Foundation.NSUserDomainMask
import platform.Foundation.create
import platform.Foundation.dataUsingEncoding
import platform.Foundation.dataWithContentsOfFile
import platform.Foundation.stringWithContentsOfFile
import platform.Foundation.timeIntervalSince1970
import platform.Foundation.writeToFile
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccessible
import platform.Security.kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.UIKit.UIApplication
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.UIKit.UIImagePNGRepresentation
import platform.UIKit.UIPasteboard
import platform.posix.memcpy

private fun iosAppSubdir(relative: String): String {
    val docs = NSSearchPathForDirectoriesInDomains(NSDocumentDirectory, NSUserDomainMask, true)
        .firstOrNull() as? String ?: ""
    val dir = "$docs/frankentile/$relative"
    NSFileManager.defaultManager.createDirectoryAtPath(
        path = dir,
        withIntermediateDirectories = true,
        attributes = null,
        error = null,
    )
    return dir
}

private fun ByteArray.toNSData(): NSData = usePinned { pinned ->
    if (isEmpty()) {
        NSData()
    } else {
        NSData.create(bytes = pinned.addressOf(0), length = size.toULong())
    }
}

private fun NSData.toByteArray(): ByteArray {
    val len = length.toInt()
    if (len <= 0) return ByteArray(0)
    val bytes = ByteArray(len)
    bytes.usePinned { pinned ->
        memcpy(pinned.addressOf(0), this.bytes, length)
    }
    return bytes
}

private class IosImageCodec : ImageCodec {
    override suspend fun decodeMetadata(bytes: ByteArray, fileName: String?): ImageMetadata {
        val format = PlatformCodecHelpers.detectUploadFormat(bytes)
        val raw = decodeRgba(bytes)
        return ImageMetadata(
            width = raw.width,
            height = raw.height,
            hasAlpha = raw.hasAlpha,
            sourceFormat = format,
            fileName = fileName,
        )
    }

    override suspend fun decodeRgba(bytes: ByteArray): RawPixelImage {
        val format = PlatformCodecHelpers.detectUploadFormat(bytes)
        val orientation = if (format == UploadFormat.JPEG) ExifOrientation.parseJpeg(bytes) else 1
        val image = UIImage(data = bytes.toNSData())
        val cgImage = image.CGImage ?: error("Unable to decode iOS UIImage bytes.")
        val width = platform.CoreGraphics.CGImageGetWidth(cgImage).toInt()
        val height = platform.CoreGraphics.CGImageGetHeight(cgImage).toInt()
        require(width > 0 && height > 0) { "Decoded iOS image has invalid dimensions." }

        val rgba = ByteArray(width * height * 4)
        val colorSpace = CGColorSpaceCreateDeviceRGB()
        try {
            rgba.usePinned { pinned ->
                val ctx = CGBitmapContextCreate(
                    data = pinned.addressOf(0),
                    width = width.toULong(),
                    height = height.toULong(),
                    bitsPerComponent = 8u,
                    bytesPerRow = (width * 4).toULong(),
                    space = colorSpace,
                    bitmapInfo = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
                ) ?: error("CGBitmapContextCreate failed.")
                try {
                    CGContextDrawImage(ctx, CGRectMake(0.0, 0.0, width.toDouble(), height.toDouble()), cgImage)
                } finally {
                    CGContextRelease(ctx)
                }
            }
        } finally {
            CGColorSpaceRelease(colorSpace)
        }
        val raw = RawPixelImage(
            width = width,
            height = height,
            rgba = rgba,
            hasAlpha = PlatformCodecHelpers.hasAnyTransparency(rgba),
        )
        return ExifOrientation.apply(raw, orientation)
    }

    override suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray {
        val uiImage = rgbaToUiImage(image)
        val nsData = when (format) {
            UploadFormat.JPEG -> UIImageJPEGRepresentation(uiImage, quality.coerceIn(1, 100) / 100.0)
            // UIKit does not provide a native WebP encoder; fall back losslessly to PNG on iOS.
            UploadFormat.PNG, UploadFormat.WEBP -> UIImagePNGRepresentation(uiImage)
        } ?: error("iOS image encode failed for $format.")
        return nsData.toByteArray()
    }

    override suspend fun encodeExport(
        image: RawPixelImage,
        config: ExportConfig,
        sourceFormat: UploadFormat,
    ): ByteArray {
        val target = PlatformCodecHelpers.resolveExportFormat(config, sourceFormat)
        return encode(image, target, config.quality)
    }

    private fun rgbaToUiImage(image: RawPixelImage): UIImage {
        val colorSpace = CGColorSpaceCreateDeviceRGB()
        try {
            val copy = image.rgba.copyOf()
            val cgImage = copy.usePinned { pinned ->
                val ctx = CGBitmapContextCreate(
                    data = pinned.addressOf(0),
                    width = image.width.toULong(),
                    height = image.height.toULong(),
                    bitsPerComponent = 8u,
                    bytesPerRow = (image.width * 4).toULong(),
                    space = colorSpace,
                    bitmapInfo = kCGBitmapByteOrder32Big or CGImageAlphaInfo.kCGImageAlphaPremultipliedLast.value,
                ) ?: error("CGBitmapContextCreate failed.")
                try {
                    CGBitmapContextCreateImage(ctx) ?: error("CGBitmapContextCreateImage failed.")
                } finally {
                    CGContextRelease(ctx)
                }
            }
            try {
                return UIImage.imageWithCGImage(cgImage)
            } finally {
                CGImageRelease(cgImage)
            }
        } finally {
            CGColorSpaceRelease(colorSpace)
        }
    }
}

private class IosFileBridge : FileBridge {
    override suspend fun saveImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<String> = runCatching {
        val dir = iosAppSubdir("exports")
        val path = "$dir/${PlatformCodecHelpers.sanitizeFileName(suggestedName)}"
        check(bytes.toNSData().writeToFile(path, atomically = true)) {
            "Failed to write export image to $path"
        }
        path
    }

    override suspend fun shareImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<Unit> = saveImage(bytes, suggestedName, mimeType).map { }
}

private class IosClipboardBridge : ClipboardBridge {
    override suspend fun readImage(): ByteArray? {
        val image = UIPasteboard.generalPasteboard.image ?: return null
        return UIImagePNGRepresentation(image)?.toByteArray()
    }

    override suspend fun writeImage(bytes: ByteArray, mimeType: String): Boolean {
        val image = UIImage(data = bytes.toNSData())
        UIPasteboard.generalPasteboard.image = image
        return true
    }
}

private class IosSecureKeyStore : SecureKeyStore {
    private val service = "net.hordeslop.frankentile"
    private val account = "ai_horde_api_key"

    override suspend fun readApiKey(): String? = memScoped {
        val query = CFDictionaryCreateMutable(null, 4, null, null) ?: return null
        val cfService = CFBridgingRetain(service)
        val cfAccount = CFBridgingRetain(account)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, cfService)
            CFDictionaryAddValue(query, kSecAttrAccount, cfAccount)
            CFDictionaryAddValue(query, kSecReturnData, kCFBooleanTrue)
            CFDictionaryAddValue(query, kSecMatchLimit, kSecMatchLimitOne)
            val result = alloc<CFTypeRefVar>()
            val status = SecItemCopyMatching(query, result.ptr)
            if (status != errSecSuccess || result.value == null) return null
            val nsData = CFBridgingRelease(result.value) as? NSData ?: return null
            nsData.toByteArray().decodeToString().trim().ifEmpty { null }
        } finally {
            cfService?.let { CFRelease(it) }
            cfAccount?.let { CFRelease(it) }
            CFRelease(query)
        }
    }

    override suspend fun writeApiKey(key: String) {
        clearApiKey()
        val data = key.trim().encodeToByteArray().toNSData()
        val attrs = CFDictionaryCreateMutable(null, 5, null, null) ?: return
        val cfService = CFBridgingRetain(service)
        val cfAccount = CFBridgingRetain(account)
        val cfData = CFBridgingRetain(data)
        try {
            CFDictionaryAddValue(attrs, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(attrs, kSecAttrService, cfService)
            CFDictionaryAddValue(attrs, kSecAttrAccount, cfAccount)
            CFDictionaryAddValue(attrs, kSecValueData, cfData)
            CFDictionaryAddValue(attrs, kSecAttrAccessible, kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly)
            SecItemAdd(attrs, null)
        } finally {
            cfService?.let { CFRelease(it) }
            cfAccount?.let { CFRelease(it) }
            cfData?.let { CFRelease(it) }
            CFRelease(attrs)
        }
    }

    override suspend fun clearApiKey() {
        val query = CFDictionaryCreateMutable(null, 3, null, null) ?: return
        val cfService = CFBridgingRetain(service)
        val cfAccount = CFBridgingRetain(account)
        try {
            CFDictionaryAddValue(query, kSecClass, kSecClassGenericPassword)
            CFDictionaryAddValue(query, kSecAttrService, cfService)
            CFDictionaryAddValue(query, kSecAttrAccount, cfAccount)
            SecItemDelete(query)
        } finally {
            cfService?.let { CFRelease(it) }
            cfAccount?.let { CFRelease(it) }
            CFRelease(query)
        }
    }
}

private class IosBlobStorage : BlobStorage {
    private val dir: String get() = iosAppSubdir("blobs")

    override suspend fun put(key: String, bytes: ByteArray) {
        val path = "$dir/${PlatformCodecHelpers.encodeStorageKey(key)}"
        bytes.toNSData().writeToFile(path, atomically = true)
    }

    override suspend fun get(key: String): ByteArray? {
        val path = "$dir/${PlatformCodecHelpers.encodeStorageKey(key)}"
        return NSData.dataWithContentsOfFile(path)?.toByteArray()
    }

    override suspend fun delete(key: String) {
        val path = "$dir/${PlatformCodecHelpers.encodeStorageKey(key)}"
        NSFileManager.defaultManager.removeItemAtPath(path, error = null)
    }

    override suspend fun keys(prefix: String): List<String> {
        val entries = NSFileManager.defaultManager.contentsOfDirectoryAtPath(dir, error = null)
            ?.mapNotNull { it as? String }
            .orEmpty()
        return entries
            .mapNotNull { PlatformCodecHelpers.decodeStorageKey(it) }
            .filter { it.startsWith(prefix) }
            .sorted()
    }

    override suspend fun totalBytes(): Long {
        val entries = NSFileManager.defaultManager.contentsOfDirectoryAtPath(dir, error = null)
            ?.mapNotNull { it as? String }
            .orEmpty()
        return entries.sumOf { name ->
            NSData.dataWithContentsOfFile("$dir/$name")?.length?.toLong() ?: 0L
        }
    }
}

private class IosAtomicTextStore : AtomicTextStore {
    private fun pathFor(name: String): String =
        "${iosAppSubdir("state")}/${PlatformCodecHelpers.sanitizeFileName(name, fallback = "state.json")}"

    override suspend fun read(name: String): String? =
        NSString.stringWithContentsOfFile(pathFor(name), encoding = NSUTF8StringEncoding, error = null)

    override suspend fun write(name: String, content: String) {
        val data = (content as NSString).dataUsingEncoding(NSUTF8StringEncoding) ?: return
        data.writeToFile(pathFor(name), atomically = true)
    }

    override suspend fun delete(name: String) {
        NSFileManager.defaultManager.removeItemAtPath(pathFor(name), error = null)
    }
}

private object IosKeepAwake : KeepAwake {
    override fun setEnabled(enabled: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = enabled
    }
}

actual fun createPlatformImageCodec(): ImageCodec = IosImageCodec()
actual fun createPlatformFileBridge(): FileBridge = IosFileBridge()
actual fun createPlatformClipboardBridge(): ClipboardBridge = IosClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = IosSecureKeyStore()
actual fun createPlatformBlobStorage(): BlobStorage = IosBlobStorage()
actual fun createPlatformAtomicTextStore(): AtomicTextStore = IosAtomicTextStore()
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = IosKeepAwake
actual fun createPlatformClock(): PlatformClock = object : PlatformClock {
    override fun nowEpochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000.0).toLong()
}
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("iOS")
