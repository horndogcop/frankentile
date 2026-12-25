// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

actual fun createPlatformImageCodec(): ImageCodec = StubImageCodec("Android")
actual fun createPlatformFileBridge(): FileBridge = StubFileBridge("Android")
actual fun createPlatformClipboardBridge(): ClipboardBridge = StubClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = StubSecureKeyStore("Android")
actual fun createPlatformBlobStorage(): BlobStorage = StubBlobStorage("Android")
actual fun createPlatformAtomicTextStore(): AtomicTextStore = StubAtomicTextStore("Android")
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = NoOpKeepAwake
actual fun createPlatformClock(): PlatformClock = object : PlatformClock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("Android")
