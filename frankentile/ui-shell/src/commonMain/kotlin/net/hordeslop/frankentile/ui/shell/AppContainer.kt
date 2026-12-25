// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.shell

import io.ktor.client.HttpClient
import net.hordeslop.frankentile.core.horde.DefaultHordeEndpointValidator
import net.hordeslop.frankentile.core.horde.DefaultRateLimitPacer
import net.hordeslop.frankentile.core.horde.HordeClient
import net.hordeslop.frankentile.core.horde.HordeEndpointValidator
import net.hordeslop.frankentile.core.horde.KtorHordeClient
import net.hordeslop.frankentile.core.horde.RateLimitPacer
import net.hordeslop.frankentile.core.horde.createDefaultHordeHttpClient
import net.hordeslop.frankentile.core.imaging.DefaultSeamHeatmapRenderer
import net.hordeslop.frankentile.core.imaging.DefaultSyntheticSampleGenerator
import net.hordeslop.frankentile.core.imaging.DefaultTilePlanner
import net.hordeslop.frankentile.core.imaging.SeamHeatmapRenderer
import net.hordeslop.frankentile.core.imaging.SyntheticSampleGenerator
import net.hordeslop.frankentile.core.imaging.TilePlanner
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.orchestrator.DefaultJobOrchestrator
import net.hordeslop.frankentile.core.orchestrator.JobOrchestrator
import net.hordeslop.frankentile.core.persistence.ArtifactCache
import net.hordeslop.frankentile.core.persistence.JobRepository
import net.hordeslop.frankentile.core.persistence.LocalArtifactCache
import net.hordeslop.frankentile.core.persistence.LocalJobRepository
import net.hordeslop.frankentile.core.persistence.LocalSettingsStore
import net.hordeslop.frankentile.core.persistence.SettingsStore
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
import kotlin.concurrent.Volatile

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
    val httpClient: HttpClient = createDefaultHordeHttpClient(),
) {
    @Volatile
    private var cachedSettings: AppSettings = AppSettings()

    fun cacheSettingsSnapshot(settings: AppSettings) {
        cachedSettings = settings
    }

    val endpointValidator: HordeEndpointValidator = DefaultHordeEndpointValidator()

    val tilePlanner: TilePlanner = DefaultTilePlanner()
    val seamHeatmapRenderer: SeamHeatmapRenderer = DefaultSeamHeatmapRenderer()
    val syntheticSampleGenerator: SyntheticSampleGenerator = DefaultSyntheticSampleGenerator()

    val settingsStore: SettingsStore = LocalSettingsStore(
        textStore = atomicTextStore,
        onCorruptData = { err -> logger.warn("SettingsStore", "Reset corrupt settings.json: ${err.message}") },
    )

    val jobRepository: JobRepository = LocalJobRepository(
        textStore = atomicTextStore,
        onCorruptData = { err -> logger.warn("JobRepository", "Reset corrupt jobs.json: ${err.message}") },
    )

    val artifactCache: ArtifactCache = LocalArtifactCache(blobStorage = blobStorage)

    val rateLimitPacer: RateLimitPacer = DefaultRateLimitPacer(
        nowEpochMillis = clock::nowEpochMillis,
    )

    val hordeClient: HordeClient = KtorHordeClient(
        httpClient = httpClient,
        baseUrlProvider = { cachedSettings.hordeBaseUrl },
        pacer = rateLimitPacer,
        endpointValidator = endpointValidator,
        nowEpochMillis = clock::nowEpochMillis,
        minIntervalMsProvider = { cachedSettings.minPollIntervalMs },
        maxIntervalMsProvider = { cachedSettings.maxPollIntervalMs },
        log = { msg -> logger.debug("HordeClient", msg) },
    )

    val jobOrchestrator: JobOrchestrator = DefaultJobOrchestrator(
        hordeClient = hordeClient,
        jobRepository = jobRepository,
        settingsStore = settingsStore,
        artifactCache = artifactCache,
        secureKeyStore = secureKeyStore,
        imageCodec = imageCodec,
        backgroundGuard = backgroundGuard,
        keepAwake = keepAwake,
        clock = clock,
        tilePlanner = tilePlanner,
    )
}
