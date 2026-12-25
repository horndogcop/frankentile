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
            canvas.toBlob(blob => {
                if (!blob) {
                    onErr('Canvas toBlob returned null');
                    return;
                }
                blob.arrayBuffer().then(buf => {
                    const bytes = new Uint8Array(buf);
                    let str = '';
                    const chunk = 0x8000;
                    for (let i = 0; i < bytes.length; i += chunk) {
                        str += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
                    }
                    onOk(btoa(str));
                }).catch(err => onErr(String(err && err.message ? err.message : err)));
            }, mimeType, quality);
        } catch (err) {
            onErr(String(err && err.message ? err.message : err));
        }
    })()""",
)

private fun jsIdbPut(
    encodedKey: String,
    base64: String,
    onOk: () -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            if (typeof indexedDB === 'undefined') { onErr('IDB_UNAVAILABLE'); return; }
            const req = indexedDB.open('frankentile_blobs', 1);
            req.onupgradeneeded = () => {
                const db = req.result;
                if (!db.objectStoreNames.contains('blobs')) db.createObjectStore('blobs');
            };
            req.onerror = () => onErr('IDB_UNAVAILABLE');
            req.onsuccess = () => {
                try {
                    const db = req.result;
                    const bin = atob(base64);
                    const bytes = new Uint8Array(bin.length);
                    for (let i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
                    const tx = db.transaction('blobs', 'readwrite');
                    tx.objectStore('blobs').put(bytes, encodedKey);
                    tx.oncomplete = () => { db.close(); onOk(); };
                    tx.onerror = () => { const msg = tx.error ? String(tx.error.message || tx.error.name) : 'write failed'; db.close(); onErr(msg); };
                    tx.onabort = () => { const msg = tx.error ? String(tx.error.message || tx.error.name) : 'write aborted'; db.close(); onErr(msg); };
                } catch (e) { onErr(String(e && e.message ? e.message : e)); }
            };
        } catch (_) { onErr('IDB_UNAVAILABLE'); }
    })()""",
)

private fun jsIdbGet(
    encodedKey: String,
    onOk: (Boolean, String) -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            if (typeof indexedDB === 'undefined') { onErr('IDB_UNAVAILABLE'); return; }
            const req = indexedDB.open('frankentile_blobs', 1);
            req.onupgradeneeded = () => {
                const db = req.result;
                if (!db.objectStoreNames.contains('blobs')) db.createObjectStore('blobs');
            };
            req.onerror = () => onErr('IDB_UNAVAILABLE');
            req.onsuccess = () => {
                try {
                    const db = req.result;
                    const tx = db.transaction('blobs', 'readonly');
                    const getReq = tx.objectStore('blobs').get(encodedKey);
                    getReq.onsuccess = () => {
                        const val = getReq.result;
                        if (val == null) { db.close(); onOk(false, ''); return; }
                        const bytes = val instanceof Uint8Array ? val : new Uint8Array(val);
                        let str = '';
                        const chunk = 0x8000;
                        for (let i = 0; i < bytes.length; i += chunk) {
                            str += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
                        }
                        db.close();
                        onOk(true, btoa(str));
                    };
                    getReq.onerror = () => { const msg = getReq.error ? String(getReq.error.message || getReq.error.name) : 'read failed'; db.close(); onErr(msg); };
                } catch (e) { onErr(String(e && e.message ? e.message : e)); }
            };
        } catch (_) { onErr('IDB_UNAVAILABLE'); }
    })()""",
)

private fun jsIdbDelete(
    encodedKey: String,
    onOk: () -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            if (typeof indexedDB === 'undefined') { onErr('IDB_UNAVAILABLE'); return; }
            const req = indexedDB.open('frankentile_blobs', 1);
            req.onupgradeneeded = () => {
                const db = req.result;
                if (!db.objectStoreNames.contains('blobs')) db.createObjectStore('blobs');
            };
            req.onerror = () => onErr('IDB_UNAVAILABLE');
            req.onsuccess = () => {
                try {
                    const db = req.result;
                    const tx = db.transaction('blobs', 'readwrite');
                    tx.objectStore('blobs').delete(encodedKey);
                    tx.oncomplete = () => { db.close(); onOk(); };
                    tx.onerror = () => { const msg = tx.error ? String(tx.error.message || tx.error.name) : 'delete failed'; db.close(); onErr(msg); };
                } catch (e) { onErr(String(e && e.message ? e.message : e)); }
            };
        } catch (_) { onErr('IDB_UNAVAILABLE'); }
    })()""",
)

private fun jsIdbKeys(
    onOk: (String) -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            if (typeof indexedDB === 'undefined') { onErr('IDB_UNAVAILABLE'); return; }
            const req = indexedDB.open('frankentile_blobs', 1);
            req.onupgradeneeded = () => {
                const db = req.result;
                if (!db.objectStoreNames.contains('blobs')) db.createObjectStore('blobs');
            };
            req.onerror = () => onErr('IDB_UNAVAILABLE');
            req.onsuccess = () => {
                try {
                    const db = req.result;
                    const tx = db.transaction('blobs', 'readonly');
                    const kReq = tx.objectStore('blobs').getAllKeys();
                    kReq.onsuccess = () => {
                        const list = (kReq.result || []).map(String);
                        db.close();
                        onOk(list.join('\n'));
                    };
                    kReq.onerror = () => { const msg = kReq.error ? String(kReq.error.message || kReq.error.name) : 'keys failed'; db.close(); onErr(msg); };
                } catch (e) { onErr(String(e && e.message ? e.message : e)); }
            };
        } catch (_) { onErr('IDB_UNAVAILABLE'); }
    })()""",
)

private fun jsIdbTotalBytes(
    onOk: (Double) -> Unit,
    onErr: (String) -> Unit,
): Unit = js(
    """(() => {
        try {
            if (typeof indexedDB === 'undefined') { onErr('IDB_UNAVAILABLE'); return; }
            const req = indexedDB.open('frankentile_blobs', 1);
            req.onupgradeneeded = () => {
                const db = req.result;
                if (!db.objectStoreNames.contains('blobs')) db.createObjectStore('blobs');
            };
            req.onerror = () => onErr('IDB_UNAVAILABLE');
            req.onsuccess = () => {
                try {
                    const db = req.result;
                    const tx = db.transaction('blobs', 'readonly');
                    let total = 0;
                    const cursorReq = tx.objectStore('blobs').openCursor();
                    cursorReq.onsuccess = () => {
                        const cursor = cursorReq.result;
                        if (cursor) {
                            const val = cursor.value;
                            if (val && typeof val.byteLength === 'number') total += val.byteLength;
                            cursor.continue();
                        } else {
                            db.close();
                            onOk(total);
                        }
                    };
                    cursorReq.onerror = () => { const msg = cursorReq.error ? String(cursorReq.error.message || cursorReq.error.name) : 'size failed'; db.close(); onErr(msg); };
                } catch (e) { onErr(String(e && e.message ? e.message : e)); }
            };
        } catch (_) { onErr('IDB_UNAVAILABLE'); }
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
 * IndexedDB-backed binary [BlobStorage] for Web/Wasm so large tile blobs persist across
 * reloads without hitting localStorage's ~5MB limit. Uses hex-encoded keys matching native
 * platforms, and gracefully falls back to an in-memory map if IndexedDB itself is blocked
 * or unavailable (while still surfacing real write/quota errors).
 */
private class WasmBlobStorage : BlobStorage {
    private val memoryFallback = LinkedHashMap<String, ByteArray>()
    private var useMemoryFallback = false

    private suspend fun <T> withIdbFallback(
        fallback: () -> T,
        idbOp: (onErr: (String) -> Unit, onFinish: (T) -> Unit) -> Unit,
    ): T {
        if (useMemoryFallback) return fallback()
        return try {
            suspendCancellableCoroutine { cont ->
                idbOp(
                    { msg -> if (cont.isActive) cont.resumeWithException(IllegalStateException(msg)) },
                    { value -> if (cont.isActive) cont.resume(value) },
                )
            }
        } catch (e: IllegalStateException) {
            if (e.message == IDB_UNAVAILABLE) {
                useMemoryFallback = true
                fallback()
            } else {
                throw e
            }
        }
    }

    override suspend fun put(key: String, bytes: ByteArray) {
        val encodedKey = PlatformCodecHelpers.encodeStorageKey(key)
        val b64 = PlatformCodecHelpers.base64Encode(bytes)
        withIdbFallback(
            fallback = { memoryFallback[key] = bytes.copyOf() },
            idbOp = { onErr, onFinish ->
                jsIdbPut(encodedKey = encodedKey, base64 = b64, onOk = { onFinish(Unit) }, onErr = onErr)
            },
        )
    }

    override suspend fun get(key: String): ByteArray? {
        val encodedKey = PlatformCodecHelpers.encodeStorageKey(key)
        return withIdbFallback(
            fallback = { memoryFallback[key]?.copyOf() },
            idbOp = { onErr, onFinish ->
                jsIdbGet(
                    encodedKey = encodedKey,
                    onOk = { found, b64 -> onFinish(if (found) PlatformCodecHelpers.base64Decode(b64) else null) },
                    onErr = onErr,
                )
            },
        )
    }

    override suspend fun delete(key: String) {
        val encodedKey = PlatformCodecHelpers.encodeStorageKey(key)
        withIdbFallback(
            fallback = {
                memoryFallback.remove(key)
                Unit
            },
            idbOp = { onErr, onFinish ->
                jsIdbDelete(encodedKey = encodedKey, onOk = { onFinish(Unit) }, onErr = onErr)
            },
        )
    }

    override suspend fun keys(prefix: String): List<String> = withIdbFallback(
        fallback = { memoryFallback.keys.filter { it.startsWith(prefix) }.sorted() },
        idbOp = { onErr, onFinish ->
            jsIdbKeys(
                onOk = { joined ->
                    val decoded = if (joined.isEmpty()) {
                        emptyList()
                    } else {
                        joined.split('\n')
                            .mapNotNull { PlatformCodecHelpers.decodeStorageKey(it) }
                            .filter { it.startsWith(prefix) }
                            .sorted()
                    }
                    onFinish(decoded)
                },
                onErr = onErr,
            )
        },
    )

    override suspend fun totalBytes(): Long = withIdbFallback(
        fallback = { memoryFallback.values.sumOf { it.size.toLong() } },
        idbOp = { onErr, onFinish ->
            jsIdbTotalBytes(onOk = { bytes -> onFinish(bytes.toLong()) }, onErr = onErr)
        },
    )

    private companion object {
        const val IDB_UNAVAILABLE = "IDB_UNAVAILABLE"
    }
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
