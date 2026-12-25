// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.persistence

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.platform.AtomicTextStore
import net.hordeslop.frankentile.core.platform.BlobStorage

val DEFAULT_PERSISTENCE_JSON: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

/**
 * Atomic JSON-backed [SettingsStore]. Corrupt or missing files safely fall back to
 * default [AppSettings] without crashing startup.
 */
class LocalSettingsStore(
    private val textStore: AtomicTextStore,
    private val json: Json = DEFAULT_PERSISTENCE_JSON,
    private val fileName: String = "settings.json",
    private val onCorruptData: (Throwable) -> Unit = {},
) : SettingsStore {

    private val mutex = Mutex()
    private val state = MutableStateFlow(AppSettings())
    private var loaded = false

    override val settings: Flow<AppSettings> = flow {
        ensureLoaded()
        emitAll(state)
    }.distinctUntilChanged()

    override suspend fun get(): AppSettings = ensureLoaded()

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        mutex.withLock {
            val current = ensureLoadedLocked()
            val updated = transform(current)
            textStore.write(fileName, json.encodeToString(updated))
            state.value = updated
        }
    }

    private suspend fun ensureLoaded(): AppSettings = mutex.withLock {
        ensureLoadedLocked()
    }

    private suspend fun ensureLoadedLocked(): AppSettings {
        if (loaded) return state.value
        val raw = textStore.read(fileName)
        val decoded = if (raw.isNullOrBlank()) {
            AppSettings()
        } else {
            try {
                json.decodeFromString<AppSettings>(raw)
            } catch (e: Throwable) {
                onCorruptData(e)
                AppSettings()
            }
        }
        state.value = decoded
        loaded = true
        return decoded
    }
}

/**
 * Atomic JSON-backed [JobRepository] storing job index records sorted by most recently updated.
 * Platform [AtomicTextStore] implementations handle temp-file + atomic rename semantics.
 */
class LocalJobRepository(
    private val textStore: AtomicTextStore,
    private val json: Json = DEFAULT_PERSISTENCE_JSON,
    private val fileName: String = "jobs.json",
    private val onCorruptData: (Throwable) -> Unit = {},
) : JobRepository {

    private val mutex = Mutex()
    private val state = MutableStateFlow<List<JobRecord>>(emptyList())
    private var loaded = false

    override val jobs: Flow<List<JobRecord>> = flow {
        ensureLoaded()
        emitAll(state)
    }.distinctUntilChanged()

    override suspend fun getById(id: JobId): JobRecord? =
        ensureLoaded().firstOrNull { it.id == id }

    override suspend fun upsert(record: JobRecord) {
        mutex.withLock {
            val current = ensureLoadedLocked()
            val updated = sortJobs(current.filterNot { it.id == record.id } + record)
            textStore.write(fileName, json.encodeToString(updated))
            state.value = updated
        }
    }

    override suspend fun delete(id: JobId) {
        mutex.withLock {
            val current = ensureLoadedLocked()
            val updated = current.filterNot { it.id == id }
            if (updated.size != current.size) {
                textStore.write(fileName, json.encodeToString(updated))
                state.value = updated
            }
        }
    }

    private suspend fun ensureLoaded(): List<JobRecord> = mutex.withLock {
        ensureLoadedLocked()
    }

    private suspend fun ensureLoadedLocked(): List<JobRecord> {
        if (loaded) return state.value
        val raw = textStore.read(fileName)
        val decoded = if (raw.isNullOrBlank()) {
            emptyList()
        } else {
            try {
                sortJobs(json.decodeFromString<List<JobRecord>>(raw))
            } catch (e: Throwable) {
                onCorruptData(e)
                emptyList()
            }
        }
        state.value = decoded
        loaded = true
        return decoded
    }

    private fun sortJobs(records: List<JobRecord>): List<JobRecord> =
        records.sortedWith(compareByDescending<JobRecord> { it.updatedAtEpochMs }.thenBy { it.id.value })
}

/**
 * [ArtifactCache] backed by platform [BlobStorage] with deterministic orphan purging
 * and byte accounting.
 */
class LocalArtifactCache(
    private val blobStorage: BlobStorage,
    private val keyPrefix: String = "",
) : ArtifactCache {

    override suspend fun putBlob(key: String, bytes: ByteArray) {
        blobStorage.put(key, bytes)
    }

    override suspend fun getBlob(key: String): ByteArray? = blobStorage.get(key)

    override suspend fun deleteBlob(key: String) {
        blobStorage.delete(key)
    }

    override suspend fun totalBytes(): Long {
        if (keyPrefix.isEmpty()) return blobStorage.totalBytes()
        return blobStorage.keys(keyPrefix).sumOf { blobStorage.get(it)?.size?.toLong() ?: 0L }
    }

    override suspend fun purgeUnused(referencedKeys: Set<String>): Long {
        var freedBytes = 0L
        for (key in blobStorage.keys(keyPrefix)) {
            if (key !in referencedKeys) {
                freedBytes += blobStorage.get(key)?.size?.toLong() ?: 0L
                blobStorage.delete(key)
            }
        }
        return freedBytes
    }

    override suspend fun clearAll() {
        for (key in blobStorage.keys(keyPrefix)) {
            blobStorage.delete(key)
        }
    }
}
