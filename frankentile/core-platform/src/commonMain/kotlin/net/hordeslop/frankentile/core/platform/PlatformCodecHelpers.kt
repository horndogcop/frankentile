// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

import net.hordeslop.frankentile.core.model.ExportConfig
import net.hordeslop.frankentile.core.model.ExportFormat
import net.hordeslop.frankentile.core.model.UploadFormat

/**
 * Shared pure-Kotlin helpers reused across all :core-platform actuals so format detection,
 * export resolution, filename/key sanitization, base64 conversion, and EXIF orientation
 * normalization have one canonical implementation.
 */
internal object PlatformCodecHelpers {

    fun detectUploadFormat(bytes: ByteArray): UploadFormat {
        if (bytes.size >= 8 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() &&
            bytes[3] == 0x47.toByte() &&
            bytes[4] == 0x0D.toByte() &&
            bytes[5] == 0x0A.toByte() &&
            bytes[6] == 0x1A.toByte() &&
            bytes[7] == 0x0A.toByte()
        ) {
            return UploadFormat.PNG
        }
        if (bytes.size >= 3 &&
            bytes[0] == 0xFF.toByte() &&
            bytes[1] == 0xD8.toByte() &&
            bytes[2] == 0xFF.toByte()
        ) {
            return UploadFormat.JPEG
        }
        if (bytes.size >= 12 &&
            bytes[0] == 'R'.code.toByte() &&
            bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() &&
            bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() &&
            bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() &&
            bytes[11] == 'P'.code.toByte()
        ) {
            return UploadFormat.WEBP
        }
        return UploadFormat.PNG
    }

    fun resolveExportFormat(config: ExportConfig, sourceFormat: UploadFormat): UploadFormat =
        when (config.format) {
            ExportFormat.MATCH_SOURCE -> sourceFormat
            ExportFormat.WEBP -> UploadFormat.WEBP
            ExportFormat.PNG -> UploadFormat.PNG
            ExportFormat.JPEG -> UploadFormat.JPEG
        }

    fun mimeTypeFor(format: UploadFormat): String = when (format) {
        UploadFormat.PNG -> "image/png"
        UploadFormat.JPEG -> "image/jpeg"
        UploadFormat.WEBP -> "image/webp"
    }

    fun extensionFor(format: UploadFormat): String = when (format) {
        UploadFormat.PNG -> "png"
        UploadFormat.JPEG -> "jpg"
        UploadFormat.WEBP -> "webp"
    }

    /** Strips directory components, traversal tokens, and control characters from save names. */
    fun sanitizeFileName(rawName: String, fallback: String = "frankentile-output.png"): String {
        val base = rawName
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        val cleaned = buildString(base.length) {
            for (ch in base) {
                val safe = ch.isLetterOrDigit() || ch == '.' || ch == '-' || ch == '_'
                append(if (safe) ch else '_')
            }
        }.trim('.').replace("..", "_")
        return if (cleaned.isEmpty()) fallback else cleaned.take(120)
    }

    /**
     * Deterministically encodes any logical blob key as lowercase hex so it is immune to
     * path traversal (`../`), special characters, and case-insensitive filesystem collisions.
     */
    fun encodeStorageKey(key: String): String {
        val bytes = key.encodeToByteArray()
        val hex = "0123456789abcdef"
        val chars = CharArray(bytes.size * 2)
        for (i in bytes.indices) {
            val v = bytes[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return chars.concatToString()
    }

    fun decodeStorageKey(encoded: String): String? {
        if (encoded.isEmpty() || encoded.length % 2 != 0) return null
        val out = ByteArray(encoded.length / 2)
        for (i in out.indices) {
            val hi = hexVal(encoded[i * 2])
            val lo = hexVal(encoded[i * 2 + 1])
            if (hi < 0 || lo < 0) return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out.decodeToString()
    }

    private fun hexVal(ch: Char): Int = when (ch) {
        in '0'..'9' -> ch - '0'
        in 'a'..'f' -> ch - 'a' + 10
        in 'A'..'F' -> ch - 'A' + 10
        else -> -1
    }

    fun hasAnyTransparency(rgba: ByteArray): Boolean {
        var i = 3
        while (i < rgba.size) {
            if ((rgba[i].toInt() and 0xFF) < 255) return true
            i += 4
        }
        return false
    }

    fun base64Encode(bytes: ByteArray): String = FrankenTileBase64.encode(bytes)

    fun base64Decode(input: String): ByteArray = FrankenTileBase64.decode(input)
}

/** Shared pure-Kotlin standard Base64 encoder/decoder reused across :core-platform and :core-orchestrator. */
object FrankenTileBase64 {
    private const val B64_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun encode(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val has1 = i + 1 < bytes.size
            val has2 = i + 2 < bytes.size
            val b1 = if (has1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (has2) bytes[i + 2].toInt() and 0xFF else 0
            val triple = (b0 shl 16) or (b1 shl 8) or b2
            out.append(B64_CHARS[(triple ushr 18) and 0x3F])
            out.append(B64_CHARS[(triple ushr 12) and 0x3F])
            out.append(if (has1) B64_CHARS[(triple ushr 6) and 0x3F] else '=')
            out.append(if (has2) B64_CHARS[triple and 0x3F] else '=')
            i += 3
        }
        return out.toString()
    }

    fun decode(input: String): ByteArray {
        val len = input.length
        if (len == 0) return ByteArray(0)

        var validChars = 0
        var padCount = 0
        var idx = 0
        while (idx < len) {
            val ch = input[idx]
            if (ch != '\n' && ch != '\r' && ch != ' ' && ch != '\t') {
                validChars++
                if (ch == '=') padCount++
            }
            idx++
        }
        val quadCount = validChars / 4
        if (quadCount == 0) return ByteArray(0)

        val maxOut = (quadCount * 3 - padCount.coerceAtMost(2)).coerceAtLeast(0)
        val out = ByteArray(maxOut)
        var outPos = 0
        var i = 0

        fun nextNonWs(): Char {
            while (i < len) {
                val c = input[i++]
                if (c != '\n' && c != '\r' && c != ' ' && c != '\t') return c
            }
            return '\u0000'
        }

        var q = 0
        while (q < quadCount) {
            val c0 = nextNonWs()
            val c1 = nextNonWs()
            val c2 = nextNonWs()
            val c3 = nextNonWs()
            val v0 = b64Val(c0)
            val v1 = b64Val(c1)
            val v2 = if (c2 == '=') 0 else b64Val(c2)
            val v3 = if (c3 == '=') 0 else b64Val(c3)
            if (v0 < 0 || v1 < 0 || v2 < 0 || v3 < 0) break
            val triple = (v0 shl 18) or (v1 shl 12) or (v2 shl 6) or v3
            if (outPos < out.size) out[outPos++] = ((triple ushr 16) and 0xFF).toByte()
            if (c2 != '=' && outPos < out.size) out[outPos++] = ((triple ushr 8) and 0xFF).toByte()
            if (c3 != '=' && outPos < out.size) out[outPos++] = (triple and 0xFF).toByte()
            q++
        }
        return if (outPos == out.size) out else out.copyOf(outPos)
    }

    private fun b64Val(ch: Char): Int = when (ch) {
        in 'A'..'Z' -> ch - 'A'
        in 'a'..'z' -> ch - 'a' + 26
        in '0'..'9' -> ch - '0' + 52
        '+' -> 62
        '/' -> 63
        else -> -1
    }
}

/**
 * Dependency-free, bounds-checked JPEG EXIF orientation parser and RGBA transformer
 * so orientation normalization runs identically inside :core-platform on every target.
 */
internal object ExifOrientation {

    fun parseJpeg(bytes: ByteArray): Int {
        if (bytes.size < 4 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte()) return 1
        var offset = 2
        while (offset + 4 <= bytes.size) {
            if (bytes[offset] != 0xFF.toByte()) return 1
            val marker = bytes[offset + 1].toInt() and 0xFF
            if (marker == 0xD9 || marker == 0xDA) return 1 // EOI / SOS
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                offset += 2
                continue
            }
            val segLen = readU16BE(bytes, offset + 2)
            if (segLen < 2 || offset + 2 + segLen > bytes.size) return 1
            if (marker == 0xE1 && segLen >= 14) {
                val start = offset + 4
                if (isExifHeader(bytes, start)) {
                    return parseTiffOrientation(bytes, start + 6, offset + 2 + segLen)
                }
            }
            offset += 2 + segLen
        }
        return 1
    }

    fun apply(image: RawPixelImage, orientation: Int): RawPixelImage {
        if (orientation <= 1 || orientation > 8) return image
        val swap = orientation in 5..8
        val outW = if (swap) image.height else image.width
        val outH = if (swap) image.width else image.height
        val out = ByteArray(outW * outH * 4)

        for (y in 0 until image.height) {
            for (x in 0 until image.width) {
                val (nx, ny) = when (orientation) {
                    2 -> (image.width - 1 - x) to y
                    3 -> (image.width - 1 - x) to (image.height - 1 - y)
                    4 -> x to (image.height - 1 - y)
                    5 -> y to x
                    6 -> (image.height - 1 - y) to x
                    7 -> (image.height - 1 - y) to (image.width - 1 - x)
                    8 -> y to (image.width - 1 - x)
                    else -> x to y
                }
                val src = (y * image.width + x) * 4
                val dst = (ny * outW + nx) * 4
                out[dst] = image.rgba[src]
                out[dst + 1] = image.rgba[src + 1]
                out[dst + 2] = image.rgba[src + 2]
                out[dst + 3] = image.rgba[src + 3]
            }
        }
        return RawPixelImage(width = outW, height = outH, rgba = out, hasAlpha = image.hasAlpha)
    }

    private fun isExifHeader(bytes: ByteArray, start: Int): Boolean =
        start + 6 <= bytes.size &&
            bytes[start] == 'E'.code.toByte() &&
            bytes[start + 1] == 'x'.code.toByte() &&
            bytes[start + 2] == 'i'.code.toByte() &&
            bytes[start + 3] == 'f'.code.toByte() &&
            bytes[start + 4] == 0.toByte() &&
            bytes[start + 5] == 0.toByte()

    private fun parseTiffOrientation(bytes: ByteArray, tiffStart: Int, end: Int): Int {
        if (tiffStart + 8 > end) return 1
        val littleEndian = when {
            bytes[tiffStart] == 'I'.code.toByte() && bytes[tiffStart + 1] == 'I'.code.toByte() -> true
            bytes[tiffStart] == 'M'.code.toByte() && bytes[tiffStart + 1] == 'M'.code.toByte() -> false
            else -> return 1
        }
        if (readU16(bytes, tiffStart + 2, littleEndian) != 0x002A) return 1
        val ifdOffset = readU32(bytes, tiffStart + 4, littleEndian)
        if (ifdOffset < 8L || tiffStart + ifdOffset + 2 > end) return 1
        val ifdPos = (tiffStart + ifdOffset).toInt()
        val entryCount = readU16(bytes, ifdPos, littleEndian)
        for (i in 0 until entryCount) {
            val entryPos = ifdPos + 2 + i * 12
            if (entryPos + 12 > end) return 1
            val tag = readU16(bytes, entryPos, littleEndian)
            if (tag == 0x0112) {
                val value = readU16(bytes, entryPos + 8, littleEndian)
                return if (value in 1..8) value else 1
            }
        }
        return 1
    }

    private fun readU16BE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 8) or (bytes[offset + 1].toInt() and 0xFF)

    private fun readU16(bytes: ByteArray, offset: Int, littleEndian: Boolean): Int {
        val b0 = bytes[offset].toInt() and 0xFF
        val b1 = bytes[offset + 1].toInt() and 0xFF
        return if (littleEndian) (b1 shl 8) or b0 else (b0 shl 8) or b1
    }

    private fun readU32(bytes: ByteArray, offset: Int, littleEndian: Boolean): Long {
        val b0 = (bytes[offset].toLong() and 0xFFL)
        val b1 = (bytes[offset + 1].toLong() and 0xFFL)
        val b2 = (bytes[offset + 2].toLong() and 0xFFL)
        val b3 = (bytes[offset + 3].toLong() and 0xFFL)
        return if (littleEndian) {
            b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        } else {
            (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
        }
    }
}
