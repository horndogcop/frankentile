// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

actual fun createPlatformImageCodec(): ImageCodec = StubImageCodec("iOS")
actual fun createPlatformFileBridge(): FileBridge = StubFileBridge("iOS")
actual fun createPlatformClipboardBridge(): ClipboardBridge = StubClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = StubSecureKeyStore("iOS")
actual fun createPlatformBlobStorage(): BlobStorage = StubBlobStorage("iOS")
actual fun createPlatformAtomicTextStore(): AtomicTextStore = StubAtomicTextStore("iOS")
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = NoOpKeepAwake
actual fun createPlatformClock(): PlatformClock = StubClock
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("iOS")
