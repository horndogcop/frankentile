// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.core.horde

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.hordeslop.frankentile.core.model.FrankenTileError
import net.hordeslop.frankentile.core.model.RateLimitState
import kotlin.math.max

/** Exception wrapper carrying a typed [FrankenTileError] inside standard Kotlin [Result]. */
class HordeCallException(
    val error: FrankenTileError,
    override val cause: Throwable? = null,
) : Exception(error.toString(), cause)

/**
 * Strips any accidental `data:image/...;base64,` prefix and whitespace so uploads strictly
 * conform to AI Horde's raw-base64 contract verified in Haidra-Org/ai-horde.
 */
internal fun normalizeRawBase64(input: String): String {
    val trimmed = input.trim()
    val marker = ";base64,"
    return if (trimmed.startsWith("data:", ignoreCase = true) && trimmed.contains(marker, ignoreCase = true)) {
        val idx = trimmed.indexOf(marker, ignoreCase = true)
        trimmed.substring(idx + marker.length).trim()
    } else {
        trimmed
    }
}

internal data class ParsedUrlHost(
    val scheme: String,
    val authority: String,
    val host: String,
    val isLoopback: Boolean,
)

internal fun parseUrlSchemeAndHost(rawUrl: String): ParsedUrlHost? {
    val schemeEnd = rawUrl.indexOf("://")
    if (schemeEnd <= 0) return null
    val scheme = rawUrl.substring(0, schemeEnd).lowercase()
    val afterScheme = rawUrl.substring(schemeEnd + 3)
    val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
    if (authority.isEmpty()) return null
    val host = if (authority.startsWith("[")) {
        val close = authority.indexOf(']')
        if (close <= 1) return null
        authority.substring(0, close + 1)
    } else {
        authority.substringBefore(':')
    }.lowercase()
    if (host.isEmpty()) return null
    val isLoopback = host == "localhost" || host == "127.0.0.1" || host == "[::1]"
    return ParsedUrlHost(scheme = scheme, authority = authority, host = host, isLoopback = isLoopback)
}

internal fun isAllowedSchemeAndHost(rawUrl: String): Boolean {
    val parsed = parseUrlSchemeAndHost(rawUrl.trim()) ?: return false
    if ('@' in parsed.authority) return false
    return parsed.scheme == "https" || (parsed.scheme == "http" && parsed.isLoopback)
}

/**
 * Validates custom AI Horde API base URLs: requires https://, allowing http:// only
 * for loopback development hosts (localhost, 127.0.0.1, [::1]).
 */
class DefaultHordeEndpointValidator : HordeEndpointValidator {
    override fun validate(rawUrl: String): Result<String> {
        val cleaned = rawUrl.trim().trimEnd('/')
        if (cleaned.isEmpty()) {
            return Result.failure(HordeCallException(FrankenTileError.InvalidEndpointUrl("URL cannot be empty.")))
        }
        if (cleaned.any { it.isWhitespace() }) {
            return Result.failure(HordeCallException(FrankenTileError.InvalidEndpointUrl("URL must not contain whitespace.")))
        }
        if ('?' in cleaned || '#' in cleaned) {
            return Result.failure(HordeCallException(FrankenTileError.InvalidEndpointUrl("URL must not include query or fragment.")))
        }

        val parsed = parseUrlSchemeAndHost(cleaned)
            ?: return Result.failure(HordeCallException(FrankenTileError.InvalidEndpointUrl("URL must include https:// scheme and host.")))
        if ('@' in parsed.authority) {
            return Result.failure(HordeCallException(FrankenTileError.InvalidEndpointUrl("URL must not embed credentials.")))
        }
        if (parsed.scheme == "http" && !parsed.isLoopback) {
            return Result.failure(
                HordeCallException(
                    FrankenTileError.InvalidEndpointUrl("Only https:// endpoints are allowed (http:// permitted only on localhost/127.0.0.1)."),
                ),
            )
        }
        if (parsed.scheme != "https" && parsed.scheme != "http") {
            return Result.failure(
                HordeCallException(FrankenTileError.InvalidEndpointUrl("Unsupported URL scheme '${parsed.scheme}'.")),
            )
        }
        return Result.success(cleaned)
    }
}

/**
 * Shared pacer enforcing both user-configured min/max polling intervals and live
 * AI Horde rate-limit headers (X-RateLimit-Reset in epoch seconds, Retry-After in delta seconds).
 */
class DefaultRateLimitPacer(
    private val nowEpochMillis: () -> Long,
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
) : RateLimitPacer {
    private val mutex = Mutex()
    private val _state = MutableStateFlow(RateLimitState())
    override val state: StateFlow<RateLimitState> = _state.asStateFlow()

    private var lastPermitEpochMs: Long = Long.MIN_VALUE
    private var nextAllowedEpochMs: Long = 0L

    override suspend fun awaitPermit(minIntervalMs: Long, maxIntervalMs: Long) {
        val safeMin = minIntervalMs.coerceAtLeast(0L)
        val safeMax = max(safeMin, maxIntervalMs)
        mutex.withLock {
            val now = nowEpochMillis()
            val minSpacingTarget = if (lastPermitEpochMs == Long.MIN_VALUE) {
                now
            } else {
                lastPermitEpochMs + safeMin
            }
            val target = max(now, max(minSpacingTarget, nextAllowedEpochMs))
            val waitMs = (target - now).coerceAtLeast(0L)
            if (waitMs > 0L) {
                // Honor Retry-After / reset deadlines directly; clamp purely passive spacing to safeMax.
                val boundedWait = if (target == nextAllowedEpochMs && nextAllowedEpochMs > minSpacingTarget) {
                    waitMs
                } else {
                    waitMs.coerceAtMost(safeMax)
                }
                delayFn(boundedWait)
            }
            lastPermitEpochMs = nowEpochMillis()
        }
    }

    override fun recordHeaders(
        limit: Int?,
        remaining: Int?,
        resetEpochSeconds: Long?,
        retryAfterSeconds: Long?,
    ) {
        val now = nowEpochMillis()
        _state.value = RateLimitState(
            limit = limit ?: _state.value.limit,
            remaining = remaining ?: _state.value.remaining,
            resetEpochSeconds = resetEpochSeconds ?: _state.value.resetEpochSeconds,
            retryAfterSeconds = retryAfterSeconds,
        )

        var requiredUntil = nextAllowedEpochMs
        val isExhausted = remaining != null && remaining <= 0
        if (isExhausted && retryAfterSeconds != null && retryAfterSeconds > 0L) {
            requiredUntil = max(requiredUntil, now + retryAfterSeconds * 1_000L)
        }
        if (isExhausted && resetEpochSeconds != null) {
            requiredUntil = max(requiredUntil, resetEpochSeconds * 1_000L)
        }
        nextAllowedEpochMs = requiredUntil
    }
}
