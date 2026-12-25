// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.persistence

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import net.hordeslop.frankentile.core.model.AlchemistUpscaler
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.NavigationLayoutMode
import net.hordeslop.frankentile.core.model.ThemeMode
import net.hordeslop.frankentile.core.model.TileConfig
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TilePlan
import net.hordeslop.frankentile.core.model.TileRect
import net.hordeslop.frankentile.core.model.TileStatus
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.testing.FakeAtomicTextStore
import net.hordeslop.frankentile.core.testing.FakeBlobStorage
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PersistenceFunctionalTest {

    private fun sampleJob(id: String, updatedAt: Long, status: JobStatus = JobStatus.RUNNING): JobRecord {
        val tileId = TileId("r0c0")
        val plan = TilePlan(
            sourceWidth = 512,
            sourceHeight = 512,
            outputWidth = 2048,
            outputHeight = 2048,
            cols = 1,
            rows = 1,
            config = TileConfig(tileSize = 512, overlap = 0, scaleFactor = 4.0),
            tiles = listOf(
                TileRect(
                    id = tileId,
                    col = 0,
                    row = 0,
                    srcX = 0,
                    srcY = 0,
                    srcWidth = 512,
                    srcHeight = 512,
                    padLeft = 0,
                    padTop = 0,
                    padRight = 0,
                    padBottom = 0,
                    targetX = 0,
                    targetY = 0,
                    targetWidth = 2048,
                    targetHeight = 2048,
                ),
            ),
        )
        return JobRecord(
            id = JobId(id),
            title = "Job $id",
            status = status,
            mode = UpscaleModeConfig.Alchemist(upscaler = AlchemistUpscaler.REAL_ESRGAN_X4_PLUS),
            plan = plan,
            sourceBlobKey = "job/$id/source.bin",
            thumbnailBlobKey = "job/$id/thumb.bin",
            createdAtEpochMs = updatedAt - 1_000L,
            updatedAtEpochMs = updatedAt,
            tiles = mapOf(
                tileId.value to TileCheckpoint(
                    tileId = tileId,
                    status = TileStatus.COMPLETED,
                    resultBlobKey = "job/$id/tile-r0c0.bin",
                    workerName = "worker-a",
                ),
            ),
        )
    }

    @Test
    fun settingsStorePersistsAcrossInstancesAndRecoversFromCorruptJson() = runTest {
        val disk = FakeAtomicTextStore()
        val store1 = LocalSettingsStore(disk)
        store1.update {
            it.copy(
                trustedWorkers = true,
                maxConcurrentTiles = 4,
                themeMode = ThemeMode.DARK,
                navigationLayoutMode = NavigationLayoutMode.MENU_DRIVEN,
            )
        }

        // Fresh instance simulates app restart.
        val store2 = LocalSettingsStore(disk)
        val loaded = store2.settings.first()
        assertTrue(loaded.trustedWorkers)
        assertEquals(4, loaded.maxConcurrentTiles)
        assertEquals(ThemeMode.DARK, loaded.themeMode)
        assertEquals(NavigationLayoutMode.MENU_DRIVEN, loaded.navigationLayoutMode)

        // Corrupt JSON falls back cleanly to defaults and reports error.
        disk.write("settings.json", "{not valid json")
        var corruptSeen = false
        val store3 = LocalSettingsStore(disk, onCorruptData = { corruptSeen = true })
        val fallback = store3.get()
        assertTrue(corruptSeen)
        assertEquals(ThemeMode.SYSTEM, fallback.themeMode)
        assertEquals(NavigationLayoutMode.ADAPTIVE, fallback.navigationLayoutMode)
        assertEquals(2, fallback.maxConcurrentTiles)
    }

    @Test
    fun jobRepositoryPersistsUpsertSortAndDeleteAcrossRestarts() = runTest {
        val disk = FakeAtomicTextStore()
        val repo1 = LocalJobRepository(disk)
        repo1.upsert(sampleJob(id = "older", updatedAt = 10_000L))
        repo1.upsert(sampleJob(id = "newer", updatedAt = 20_000L))
        repo1.upsert(sampleJob(id = "older", updatedAt = 30_000L, status = JobStatus.COMPLETED))

        val repo2 = LocalJobRepository(disk)
        val all = repo2.jobs.first()
        assertEquals(listOf(JobId("older"), JobId("newer")), all.map { it.id })
        assertEquals(JobStatus.COMPLETED, repo2.getById(JobId("older"))?.status)

        repo2.delete(JobId("newer"))
        val repo3 = LocalJobRepository(disk)
        assertEquals(listOf(JobId("older")), repo3.jobs.first().map { it.id })
        assertNull(repo3.getById(JobId("newer")))
    }

    @Test
    fun jobRepositoryRecoversFromCorruptJsonWithoutCrashing() = runTest {
        val disk = FakeAtomicTextStore(mapOf("jobs.json" to "[corrupt"))
        var reported: Throwable? = null
        val repo = LocalJobRepository(disk, onCorruptData = { reported = it })
        assertEquals(emptyList(), repo.jobs.first())
        assertNotNull(reported)
    }

    @Test
    fun artifactCacheAccountsBytesPurgesOrphansAndClearsAll() = runTest {
        val blobs = FakeBlobStorage()
        val cache = LocalArtifactCache(blobs, keyPrefix = "job/")

        blobs.put("unrelated/keep.bin", ByteArray(100))
        cache.putBlob("job/a/source.bin", byteArrayOf(1, 2, 3, 4))
        cache.putBlob("job/a/tile.bin", byteArrayOf(5, 6, 7, 8, 9, 10))
        cache.putBlob("job/orphan/tile.bin", byteArrayOf(11, 12, 13))

        assertEquals(13L, cache.totalBytes())
        assertContentEquals(byteArrayOf(1, 2, 3, 4), cache.getBlob("job/a/source.bin"))

        val freed = cache.purgeUnused(setOf("job/a/source.bin", "job/a/tile.bin"))
        assertEquals(3L, freed)
        assertNull(cache.getBlob("job/orphan/tile.bin"))
        assertEquals(10L, cache.totalBytes())
        assertNotNull(blobs.get("unrelated/keep.bin"))

        cache.clearAll()
        assertEquals(0L, cache.totalBytes())
        assertNotNull(blobs.get("unrelated/keep.bin"))
    }

    @Test
    fun jobRepositoryDeserializesLegacyIntegerScaleFactorsAndMissingRequestDimensions() = runTest {
        val legacyJson = """
            [
              {
                "id": "legacy-1",
                "title": "legacy.png",
                "status": "IDLE",
                "mode": {
                  "type": "net.hordeslop.frankentile.core.model.UpscaleModeConfig.Img2Img",
                  "model": "stable_diffusion",
                  "prompt": "sharp",
                  "inlineUpscaleFactor": 2
                },
                "plan": {
                  "sourceWidth": 512,
                  "sourceHeight": 512,
                  "outputWidth": 1024,
                  "outputHeight": 1024,
                  "cols": 1,
                  "rows": 1,
                  "config": {
                    "tileSize": 512,
                    "overlap": 0,
                    "scaleFactor": 2
                  },
                  "tiles": [
                    {
                      "id": "r0_c0",
                      "col": 0,
                      "row": 0,
                      "srcX": 0,
                      "srcY": 0,
                      "srcWidth": 512,
                      "srcHeight": 512,
                      "padLeft": 0,
                      "padTop": 0,
                      "padRight": 0,
                      "padBottom": 0,
                      "targetX": 0,
                      "targetY": 0,
                      "targetWidth": 1024,
                      "targetHeight": 1024
                    }
                  ]
                },
                "sourceBlobKey": "job/legacy-1/source.bin",
                "createdAtEpochMs": 1000,
                "updatedAtEpochMs": 1000,
                "tiles": {}
              }
            ]
        """.trimIndent()
        val disk = FakeAtomicTextStore(mapOf("jobs.json" to legacyJson))
        val repo = LocalJobRepository(disk)
        val loaded = repo.jobs.first().single()
        assertEquals(2.0, loaded.mode.scaleFactor)
        assertEquals(2.0, loaded.plan.config.scaleFactor)
        assertEquals(1024, loaded.plan.tiles.single().effectiveRequestWidth)
        assertEquals(1024, loaded.plan.tiles.single().effectiveRequestHeight)
    }
}
