// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.platform

actual fun createPlatformImageCodec(): ImageCodec = StubImageCodec("Wasm")
actual fun createPlatformFileBridge(): FileBridge = StubFileBridge("Wasm")
actual fun createPlatformClipboardBridge(): ClipboardBridge = StubClipboardBridge()
actual fun createPlatformSecureKeyStore(): SecureKeyStore = StubSecureKeyStore("Wasm")
actual fun createPlatformBlobStorage(): BlobStorage = StubBlobStorage("Wasm")
actual fun createPlatformAtomicTextStore(): AtomicTextStore = StubAtomicTextStore("Wasm")
actual fun createPlatformBackgroundGuard(): BackgroundGuard = NoOpBackgroundGuard
actual fun createPlatformKeepAwake(): KeepAwake = NoOpKeepAwake
actual fun createPlatformClock(): PlatformClock = StubClock
actual fun createPlatformLogger(): PlatformLogger = SimpleLogger("Wasm")
