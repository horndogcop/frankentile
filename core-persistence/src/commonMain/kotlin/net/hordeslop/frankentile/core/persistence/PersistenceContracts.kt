// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.persistence

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.HordeTaskId
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.TileId
import net.hordeslop.frankentile.core.model.TileOverride
import net.hordeslop.frankentile.core.model.TilePlan
import net.hordeslop.frankentile.core.model.TileStatus
import net.hordeslop.frankentile.core.model.UpscaleModeConfig

@Serializable
data class TileCheckpoint(
    val tileId: TileId,
    val status: TileStatus = TileStatus.QUEUED,
    val hordeTaskId: HordeTaskId? = null,
    val resultBlobKey: String? = null,
    val workerName: String? = null,
    val latencyMs: Long? = null,
    val attempts: Int = 0,
    val lastError: String? = null,
    val override: TileOverride? = null,
)

@Serializable
data class JobRecord(
    val id: JobId,
    val title: String,
    val status: JobStatus,
    val mode: UpscaleModeConfig,
    val plan: TilePlan,
    val sourceBlobKey: String,
    val thumbnailBlobKey: String? = null,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val tiles: Map<String, TileCheckpoint> = emptyMap(),
)

interface SettingsStore {
    val settings: Flow<AppSettings>
    suspend fun get(): AppSettings
    suspend fun update(transform: (AppSettings) -> AppSettings)
}

interface JobRepository {
    val jobs: Flow<List<JobRecord>>
    suspend fun getById(id: JobId): JobRecord?
    suspend fun upsert(record: JobRecord)
    suspend fun delete(id: JobId)
}

interface ArtifactCache {
    suspend fun putBlob(key: String, bytes: ByteArray)
    suspend fun getBlob(key: String): ByteArray?
    suspend fun deleteBlob(key: String)
    suspend fun totalBytes(): Long
    suspend fun purgeUnused(referencedKeys: Set<String>): Long
    suspend fun clearAll()
}
