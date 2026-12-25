// SPDX-License-Identifier: Apache-2.0 OR Unlicense

@file:OptIn(ExperimentalWasmJsInterop::class)

package net.hordeslop.frankentile.core.platform

import kotlinx.coroutines.suspendCancellableCoroutine
import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.UploadFormat
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.js.ExperimentalWasmJsInterop

private fun jsNowMillis(): Double = js("Date.now()")

private fun jsLocalStorageGet(key: String): String? =
    js("(() => { try { return window.localStorage.getItem(key); } catch (_) { return null; } })()")

private fun jsLocalStorageSet(key: String, value: String): Boolean =
    js("(() => { try { window.localStorage.setItem(key, value); return true; } catch (_) { return false; } })()")

private fun jsLocalStorageRemove(key: String): Unit =
    js("(() => { try { window.localStorage.removeItem(key); } catch (_) {} })()")

private fun jsGetDocumentTitle(): String =
    js("(() => { try { return document.title || 'FrankenTile'; } catch (_) { return 'FrankenTile'; } })()")

private fun jsSetDocumentTitle(title: String): Unit =
    js("(() => { try { document.title = title; } catch (_) {} })()")

private fun jsTriggerDownload(base64: String, fileName: String, mimeType: String): Boolean =
    js(
        """(() => {
            try {
                const bin = atob(base64);
                const bytes = new Uint8Array(bin.length);
                for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                const blob = new Blob([bytes], { type: mimeType });
                const url = URL.createObjectURL(blob);
                const a = document.createElement('a');
                a.href = url;
                a.download = fileName;
                a.style.display = 'none';
                document.body.appendChild(a);
                a.click();
                document.body.removeChild(a);
                setTimeout(() => URL.revokeObjectURL(url), 1000);
                return true;
            } catch (_) {
                return false;
            }
        })()""",
    )

private fun jsSetWakeLock(enabled: Boolean): Unit =
    js(
        """(() => {
            try {
                if (!navigator.wakeLock) return;
                if (enabled) {
                    if (!window.__ftWakeLock) {
                        navigator.wakeLock.request('screen').then(s => { window.__ftWakeLock = s; }).catch(() => {});
                    }
                } else if (window.__ftWakeLock) {
                    window.__ftWakeLock.release().catch(() => {});
                    window.__ftWakeLock = null;
                }
            } catch (_) {}
        })()""",
    )

private fun jsDecodeImageToRgba(
    base64: String,
    mimeType: String,
    onOk: (Int, Int, String) -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            const bin = atob(base64);
            const bytes = new Uint8Array(bin.length);
            for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
            const blob = new Blob([bytes], { type: mimeType });
            createImageBitmap(blob, { imageOrientation: 'from-image' }).then(bmp => {
                const canvas = document.createElement('canvas');
                canvas.width = bmp.width;
                canvas.height = bmp.height;
                const ctx = canvas.getContext('2d');
                ctx.drawImage(bmp, 0, 0);
                const data = ctx.getImageData(0, 0, bmp.width, bmp.height).data;
                let str = '';
                const chunk = 0x8000;
                for (let i = 0; i < data.length; i += chunk) {
                    str += String.fromCharCode.apply(null, data.subarray(i, i + chunk));
                }
                const outB64 = btoa(str);
                if (bmp.close) bmp.close();
                onOk(canvas.width, canvas.height, outB64);
            }).catch(err => onErr(String(err && err.message ? err.message : err)));
        } catch (err) {
            onErr(String(err && err.message ? err.message : err));
        }
    })()""",
)

private fun jsEncodeRgba(
    width: Int,
    height: Int,
    rgbaBase64: String,
    mimeType: String,
    quality: Double,
    onOk: (String) -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            const bin = atob(rgbaBase64);
            const rgba = new Uint8ClampedArray(bin.length);
            for (let i = 0; i < bin.length; i++) rgba[i] = bin.charCodeAt(i);
            const canvas = document.createElement('canvas');
            canvas.width = width;
            canvas.height = height;
            const ctx = canvas.getContext('2d');
            ctx.putImageData(new ImageData(rgba, width, height), 0, 0);
            const dataUrl = canvas.toDataURL(mimeType, quality);
            const idx = dataUrl.indexOf(',');
            if (idx < 0) {
                onErr('Canvas toDataURL returned invalid output');
                return;
            }
            onOk(dataUrl.substring(idx + 1));
        } catch (err) {
            onErr(String(err && err.message ? err.message : err));
        }
    })()""",
)

private class WasmImageCodec : ImageCodec {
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
        val mime = PlatformCodecHelpers.mimeTypeFor(format)
        val b64 = PlatformCodecHelpers.base64Encode(bytes)
        return suspendCancellableCoroutine { cont ->
            jsDecodeImageToRgba(
                base64 = b64,
                mimeType = mime,
                onOk = { width, height, rgbaB64 ->
                    val rgba = PlatformCodecHelpers.base64Decode(rgbaB64)
                    val hasAlpha = PlatformCodecHelpers.hasAnyTransparency(rgba)
                    if (cont.isActive) {
                        cont.resume(RawPixelImage(width = width, height = height, rgba = rgba, hasAlpha = hasAlpha))
                    }
                },
                onErr = { msg ->
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Wasm image decode failed: $msg"))
                },
            )
        }
    }

    override suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray {
        val mime = PlatformCodecHelpers.mimeTypeFor(format)
        val rgbaB64 = PlatformCodecHelpers.base64Encode(image.rgba)
        val q = (quality.coerceIn(1, 100) / 100.0)
        return suspendCancellableCoroutine { cont ->
            jsEncodeRgba(
                width = image.width,
                height = image.height,
                rgbaBase64 = rgbaB64,
                mimeType = mime,
                quality = q,
                onOk = { outB64 ->
                    if (cont.isActive) cont.resume(PlatformCodecHelpers.base64Decode(outB64))
                },
                onErr = { msg ->
                    if (cont.isActive) cont.resumeWithException(IllegalStateException("Wasm image encode failed: $msg"))
                },
            )
        }
    }

    override suspend fun encodeExport(
        image: RawPixelImage,
        config: ExportConfig,
        sourceFormat: UploadFormat,
    ): ByteArray {
        val target = PlatformCodecHelpers.resolveExportFormat(config, sourceFormat)
        // Fresh Canvas toDataURL strips EXIF/IPTC metadata automatically.
        return encode(image, target, config.quality)
    }
}

private class WasmFileBridge : FileBridge {
    override suspend fun saveImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<String> {
        val safeName = PlatformCodecHelpers.sanitizeFileName(suggestedName)
        val b64 = PlatformCodecHelpers.base64Encode(bytes)
        return if (jsTriggerDownload(b64, safeName, mimeType)) {
            Result.success(safeName)
        } else {
            Result.failure(IllegalStateException("Browser download failed."))
        }
    }

    override suspend fun shareImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<Unit> = saveImage(bytes, suggestedName, mimeType).map { }
}

/**
 * Browser origin-scoped storage (localStorage). Not hardware-keychain encrypted; UI settings
 * should surface this caveat on Web/Wasm.
 */
private class WasmSecureKeyStore : SecureKeyStore {
    private val keyName = "frankentile:api_key"
    override suspend fun readApiKey(): String? = jsLocalStorageGet(keyName)?.trim()?.ifEmpty { null }
    override suspend fun writeApiKey(key: String) {
        jsLocalStorageSet(keyName, key.trim())
    }
    override suspend fun clearApiKey() {
        jsLocalStorageRemove(keyName)
    }
}

/**
 * In-memory tile blob cache for Web/Wasm to avoid hitting localStorage's ~5MB quota during
 * multi-megapixel upscales. OPFS/IndexedDB persistence can be layered in later.
 */
private class WasmBlobStorage : BlobStorage {
    private val blobs = LinkedHashMap<String, ByteArray>()

    override suspend fun put(key: String, bytes: ByteArray) {
        blobs[key] = bytes.copyOf()
    }

    override suspend fun get(key: String): ByteArray? = blobs[key]?.copyOf()

    override suspend fun delete(key: String) {
        blobs.remove(key)
    }

    override suspend fun keys(prefix: String): List<String> =
        blobs.keys.filter { it.startsWith(prefix) }.sorted()

    override suspend fun totalBytes(): Long = blobs.values.sumOf { it.size.toLong() }
}

private class WasmAtomicTextStore : AtomicTextStore {
    private fun storageKey(name: String): String =
        "frankentile:state:${PlatformCodecHelpers.sanitizeFileName(name, fallback = "state.json")}"

    override suspend fun read(name: String): String? = jsLocalStorageGet(storageKey(name))

    override suspend fun write(name: String, content: String) {
        check(jsLocalStorageSet(storageKey(name), content)) {
            "localStorage write failed (quota exceeded or storage blocked)."
        }
    }

    override suspend fun delete(name: String) {
        jsLocalStorageRemove(storageKey(name))
    }
}

private object WasmBackgroundGuard : BackgroundGuard {
    private var originalTitle: String? = null

    override fun beginActiveJob(jobTitle: String, progressFraction: Float) {
        if (originalTitle == null) originalTitle = jsGetDocumentTitle()
        val pct = (progressFraction.coerceIn(0f, 1f) * 100f).toInt()
        jsSetDocumentTitle("($pct%) $jobTitle — FrankenTile")
    }

    override fun updateProgress(progressFraction: Float, subtitle: String) {
        val pct = (progressFraction.coerceIn(0f, 1f) * 100f).toInt()
        jsSetDocumentTitle("($pct%) $subtitle — FrankenTile")
    }

    override fun endActiveJob() {
        originalTitle?.let { jsSetDocumentTitle(it) }
        originalTitle = null
    }
}

private object WasmKeepAwake : KeepAwake {
    override fun setEnabled(enabled: Boolean) {
        jsSetWakeLock(enabled)
    }
}

actual fun createPlatformImageCodec(): ImageCodec = WasmImageCodec()
actual fun createPlatformFileBridge(): FileBridge = WasmFileBridge()
actual fun createPlatformClipboardBridge(): ClipboardBridge = StubClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = WasmSecureKeyStore()
actual fun createPlatformBlobStorage(): BlobStorage = WasmBlobStorage()
actual fun createPlatformAtomicTextStore(): AtomicTextStore = WasmAtomicTextStore()
actual fun createPlatformBackgroundGuard(): BackgroundGuard = WasmBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = WasmKeepAwake
actual fun createPlatformClock(): PlatformClock = object : PlatformClock {
    override fun nowEpochMillis(): Long = jsNowMillis().toLong()
}
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("Wasm")
