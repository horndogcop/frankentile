// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.shell

import net.hordeslop.frankentile.core.platform.AtomicTextStore
import net.hordeslop.frankentile.core.platform.BackgroundGuard
import net.hordeslop.frankentile.core.platform.BlobStorage
import net.hordeslop.frankentile.core.platform.ClipboardBridge
import net.hordeslop.frankentile.core.platform.FileBridge
import net.hordeslop.frankentile.core.platform.ImageCodec
import net.hordeslop.frankentile.core.platform.KeepAwake
import net.hordeslop.frankentile.core.platform.PlatformClock
import net.hordeslop.frankentile.core.platform.PlatformLogger
import net.hordeslop.frankentile.core.platform.SecureKeyStore
import net.hordeslop.frankentile.core.platform.createPlatformAtomicTextStore
import net.hordeslop.frankentile.core.platform.createPlatformBackgroundGuard
import net.hordeslop.frankentile.core.platform.createPlatformBlobStorage
import net.hordeslop.frankentile.core.platform.createPlatformClipboardBridge
import net.hordeslop.frankentile.core.platform.createPlatformClock
import net.hordeslop.frankentile.core.platform.createPlatformFileBridge
import net.hordeslop.frankentile.core.platform.createPlatformImageCodec
import net.hordeslop.frankentile.core.platform.createPlatformKeepAwake
import net.hordeslop.frankentile.core.platform.createPlatformLogger
import net.hordeslop.frankentile.core.platform.createPlatformSecureKeyStore

/**
 * Manual, Wasm-safe DI container replacing Koin/Hilt for zero-bloat cross-platform wiring.
 */
class AppContainer(
    val imageCodec: ImageCodec = createPlatformImageCodec(),
    val fileBridge: FileBridge = createPlatformFileBridge(),
    val clipboardBridge: ClipboardBridge = createPlatformClipboardBridge(),
    val secureKeyStore: SecureKeyStore = createPlatformSecureKeyStore(),
    val blobStorage: BlobStorage = createPlatformBlobStorage(),
    val atomicTextStore: AtomicTextStore = createPlatformAtomicTextStore(),
    val backgroundGuard: BackgroundGuard = createPlatformBackgroundGuard(),
    val keepAwake: KeepAwake = createPlatformKeepAwake(),
    val clock: PlatformClock = createPlatformClock(),
    val logger: PlatformLogger = createPlatformLogger(),
)
