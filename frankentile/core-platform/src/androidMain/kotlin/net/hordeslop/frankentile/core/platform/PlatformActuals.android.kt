// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.view.WindowManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ImageMetadata
import net.hordeslop.frankentile.core.model.UploadFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Holds the Android application context and a weak reference to the active Activity so
 * :core-platform actuals can stay parameterless in commonMain without leaking Activities.
 */
object AndroidPlatformContext {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var activityRef: WeakReference<Activity>? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    fun attachActivity(activity: Activity) {
        appContext = activity.applicationContext
        activityRef = WeakReference(activity)
    }

    fun detachActivity(activity: Activity) {
        if (activityRef?.get() === activity) {
            activityRef = null
        }
    }

    internal fun requireAppContext(): Context =
        checkNotNull(appContext) { "AndroidPlatformContext.init(context) must be called in Application.onCreate()." }

    internal fun currentActivity(): Activity? = activityRef?.get()
}

private fun writeFileAtomically(target: File, bytes: ByteArray) {
    target.parentFile?.mkdirs()
    val tmp = File(target.parentFile, ".${target.name}.${System.nanoTime()}.tmp")
    try {
        FileOutputStream(tmp).use { it.write(bytes) }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    } finally {
        if (tmp.exists()) tmp.delete()
    }
}

private class AndroidImageCodec : ImageCodec {
    override suspend fun decodeMetadata(bytes: ByteArray, fileName: String?): ImageMetadata =
        withContext(Dispatchers.IO) {
            val format = PlatformCodecHelpers.detectUploadFormat(bytes)
            val orientation = if (format == UploadFormat.JPEG) ExifOrientation.parseJpeg(bytes) else 1
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            require(opts.outWidth > 0 && opts.outHeight > 0) { "Unable to decode image metadata." }
            val swap = orientation in 5..8
            ImageMetadata(
                width = if (swap) opts.outHeight else opts.outWidth,
                height = if (swap) opts.outWidth else opts.outHeight,
                hasAlpha = format != UploadFormat.JPEG,
                sourceFormat = format,
                fileName = fileName,
            )
        }

    override suspend fun decodeRgba(bytes: ByteArray): RawPixelImage =
        withContext(Dispatchers.IO) {
            val format = PlatformCodecHelpers.detectUploadFormat(bytes)
            val orientation = if (format == UploadFormat.JPEG) ExifOrientation.parseJpeg(bytes) else 1
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                ?: error("Unable to decode image bytes via BitmapFactory.")
            val bitmap = if (decoded.config == Bitmap.Config.ARGB_8888) {
                decoded
            } else {
                decoded.copy(Bitmap.Config.ARGB_8888, false).also { decoded.recycle() }
            }
            val raw = try {
                bitmapToRgba(bitmap)
            } finally {
                bitmap.recycle()
            }
            ExifOrientation.apply(raw, orientation)
        }

    override suspend fun encode(image: RawPixelImage, format: UploadFormat, quality: Int): ByteArray =
        withContext(Dispatchers.IO) {
            val bitmap = rgbaToBitmap(image)
            try {
                val out = ByteArrayOutputStream()
                val compressFormat = when (format) {
                    UploadFormat.PNG -> Bitmap.CompressFormat.PNG
                    UploadFormat.JPEG -> Bitmap.CompressFormat.JPEG
                    UploadFormat.WEBP -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Bitmap.CompressFormat.WEBP_LOSSY
                        } else {
                            @Suppress("DEPRECATION")
                            Bitmap.CompressFormat.WEBP
                        }
                    }
                }
                check(bitmap.compress(compressFormat, quality.coerceIn(1, 100), out)) {
                    "Bitmap.compress failed for $format."
                }
                out.toByteArray()
            } finally {
                bitmap.recycle()
            }
        }

    override suspend fun encodeExport(
        image: RawPixelImage,
        config: ExportConfig,
        sourceFormat: UploadFormat,
    ): ByteArray {
        val target = PlatformCodecHelpers.resolveExportFormat(config, sourceFormat)
        // Fresh Bitmap compression drops EXIF/IPTC metadata automatically.
        return encode(image, target, config.quality)
    }

    private fun bitmapToRgba(bitmap: Bitmap): RawPixelImage {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val rgba = ByteArray(w * h * 4)
        var hasAlpha = false
        for (i in pixels.indices) {
            val px = pixels[i]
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

    private fun rgbaToBitmap(image: RawPixelImage): Bitmap {
        val pixels = IntArray(image.width * image.height)
        for (i in pixels.indices) {
            val o = i * 4
            val r = image.rgba[o].toInt() and 0xFF
            val g = image.rgba[o + 1].toInt() and 0xFF
            val b = image.rgba[o + 2].toInt() and 0xFF
            val a = image.rgba[o + 3].toInt() and 0xFF
            pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(pixels, image.width, image.height, Bitmap.Config.ARGB_8888)
    }
}

private class AndroidFileBridge : FileBridge {
    override suspend fun saveImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val context = AndroidPlatformContext.requireAppContext()
            val safeName = PlatformCodecHelpers.sanitizeFileName(suggestedName)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, safeName)
                    put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FrankenTile")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: error("MediaStore insert returned null.")
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                    ?: error("Failed to open MediaStore output stream.")
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                uri.toString()
            } else {
                val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "FrankenTile")
                dir.mkdirs()
                val target = File(dir, safeName)
                writeFileAtomically(target, bytes)
                target.absolutePath
            }
        }
    }

    override suspend fun shareImage(
        bytes: ByteArray,
        suggestedName: String,
        mimeType: String,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val context = AndroidPlatformContext.requireAppContext()
            val saved = saveImage(bytes, suggestedName, mimeType).getOrThrow()
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, android.net.Uri.parse(saved))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(shareIntent, suggestedName).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }
}

private class AndroidClipboardBridge : ClipboardBridge {
    override suspend fun readImage(): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            val context = AndroidPlatformContext.requireAppContext()
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching null
            val item = cm.primaryClip?.getItemAt(0) ?: return@runCatching null
            val uri = item.uri ?: return@runCatching null
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }.getOrNull()
    }

    override suspend fun writeImage(bytes: ByteArray, mimeType: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val saved = AndroidFileBridge().saveImage(bytes, "frankentile-clipboard.png", mimeType).getOrNull()
                ?: return@runCatching false
            val context = AndroidPlatformContext.requireAppContext()
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return@runCatching false
            val clip = ClipData.newUri(context.contentResolver, "FrankenTile Image", android.net.Uri.parse(saved))
            cm.setPrimaryClip(clip)
            true
        }.getOrDefault(false)
    }
}

/**
 * Encrypts the AI Horde API key with an AES-256-GCM key held inside the hardware-backed
 * Android Keystore, avoiding deprecated androidx.security wrappers.
 */
private class AndroidSecureKeyStore : SecureKeyStore {
    private val prefsName = "frankentile_secure_prefs"
    private val prefKey = "ai_horde_api_key_gcm"
    private val alias = "frankentile_api_key_master"

    private fun getOrCreateMasterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return gen.generateKey()
    }

    override suspend fun readApiKey(): String? = withContext(Dispatchers.IO) {
        val prefs = AndroidPlatformContext.requireAppContext().getSharedPreferences(prefsName, Context.MODE_PRIVATE)
        val stored = prefs.getString(prefKey, null) ?: return@withContext null
        runCatching {
            val parts = stored.split(':', limit = 2)
            if (parts.size != 2) return@runCatching null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val ct = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateMasterKey(), GCMParameterSpec(128, iv))
            cipher.doFinal(ct).toString(Charsets.UTF_8).trim().ifEmpty { null }
        }.getOrNull()
    }

    override suspend fun writeApiKey(key: String) = withContext(Dispatchers.IO) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateMasterKey())
        val ct = cipher.doFinal(key.trim().toByteArray(Charsets.UTF_8))
        val encoded = "${Base64.encodeToString(cipher.iv, Base64.NO_WRAP)}:${Base64.encodeToString(ct, Base64.NO_WRAP)}"
        AndroidPlatformContext.requireAppContext()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .putString(prefKey, encoded)
            .apply()
    }

    override suspend fun clearApiKey() = withContext(Dispatchers.IO) {
        AndroidPlatformContext.requireAppContext()
            .getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            .edit()
            .remove(prefKey)
            .apply()
    }
}

private class AndroidBlobStorage : BlobStorage {
    private fun dir(): File = File(AndroidPlatformContext.requireAppContext().filesDir, "frankentile/blobs").apply {
        mkdirs()
    }

    override suspend fun put(key: String, bytes: ByteArray) = withContext(Dispatchers.IO) {
        writeFileAtomically(File(dir(), PlatformCodecHelpers.encodeStorageKey(key)), bytes)
    }

    override suspend fun get(key: String): ByteArray? = withContext(Dispatchers.IO) {
        val file = File(dir(), PlatformCodecHelpers.encodeStorageKey(key))
        if (!file.isFile) return@withContext null
        file.readBytes()
    }

    override suspend fun delete(key: String) = withContext(Dispatchers.IO) {
        File(dir(), PlatformCodecHelpers.encodeStorageKey(key)).delete()
        Unit
    }

    override suspend fun keys(prefix: String): List<String> = withContext(Dispatchers.IO) {
        dir().listFiles()
            ?.asSequence()
            ?.filter { it.isFile }
            ?.mapNotNull { PlatformCodecHelpers.decodeStorageKey(it.name) }
            ?.filter { it.startsWith(prefix) }
            ?.sorted()
            ?.toList()
            .orEmpty()
    }

    override suspend fun totalBytes(): Long = withContext(Dispatchers.IO) {
        dir().listFiles()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
    }
}

private class AndroidAtomicTextStore : AtomicTextStore {
    private fun file(name: String): File = File(
        File(AndroidPlatformContext.requireAppContext().filesDir, "frankentile/state").apply { mkdirs() },
        PlatformCodecHelpers.sanitizeFileName(name, fallback = "state.json"),
    )

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        val target = file(name)
        if (!target.isFile) return@withContext null
        target.readText(Charsets.UTF_8)
    }

    override suspend fun write(name: String, content: String) = withContext(Dispatchers.IO) {
        writeFileAtomically(file(name), content.toByteArray(Charsets.UTF_8))
    }

    override suspend fun delete(name: String) = withContext(Dispatchers.IO) {
        file(name).delete()
        Unit
    }
}

private object AndroidKeepAwake : KeepAwake {
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun setEnabled(enabled: Boolean) {
        mainHandler.post {
            val window = AndroidPlatformContext.currentActivity()?.window ?: return@post
            if (enabled) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }
}

actual fun createPlatformImageCodec(): ImageCodec = AndroidImageCodec()
actual fun createPlatformFileBridge(): FileBridge = AndroidFileBridge()
actual fun createPlatformClipboardBridge(): ClipboardBridge = AndroidClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = AndroidSecureKeyStore()
actual fun createPlatformBlobStorage(): BlobStorage = AndroidBlobStorage()
actual fun createPlatformAtomicTextStore(): AtomicTextStore = AndroidAtomicTextStore()
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = AndroidKeepAwake
actual fun createPlatformClock(): PlatformClock = object : PlatformClock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("Android")
