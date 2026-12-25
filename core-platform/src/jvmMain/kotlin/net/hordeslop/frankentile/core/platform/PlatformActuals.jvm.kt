// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

actual fun createPlatformImageCodec(): ImageCodec = StubImageCodec("JVM")
actual fun createPlatformFileBridge(): FileBridge = StubFileBridge("JVM")
actual fun createPlatformClipboardBridge(): ClipboardBridge = StubClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = StubSecureKeyStore("JVM")
actual fun createPlatformBlobStorage(): BlobStorage = StubBlobStorage("JVM")
actual fun createPlatformAtomicTextStore(): AtomicTextStore = StubAtomicTextStore("JVM")
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = NoOpKeepAwake
actual fun createPlatformClock(): PlatformClock = object : PlatformClock {
    override fun nowEpochMillis(): Long = System.currentTimeMillis()
}
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("JVM")
