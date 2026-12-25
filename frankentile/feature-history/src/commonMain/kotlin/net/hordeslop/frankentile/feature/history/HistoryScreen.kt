// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.feature.history

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.hordeslop.frankentile.core.model.JobId
import net.hordeslop.frankentile.core.model.JobStatus
import net.hordeslop.frankentile.core.model.TileStatus
import net.hordeslop.frankentile.core.model.UpscaleModeConfig
import net.hordeslop.frankentile.core.model.UserQuota
import net.hordeslop.frankentile.core.persistence.JobRecord
import net.hordeslop.frankentile.ui.design.FtBanner
import net.hordeslop.frankentile.ui.design.FtButton
import net.hordeslop.frankentile.ui.design.FtKeyValueRow
import net.hordeslop.frankentile.ui.design.FtOutlinedButton
import net.hordeslop.frankentile.ui.design.FtSectionHeader
import net.hordeslop.frankentile.ui.design.FtSurfaceCard
import net.hordeslop.frankentile.ui.design.formatDecimal
import net.hordeslop.frankentile.ui.design.formatScaleFactor

data class HistoryUiState(
    val jobs: List<JobRecord> = emptyList(),
    val activeQuota: UserQuota? = null,
    val isRefreshingAccount: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@Composable
fun HistoryScreen(
    state: HistoryUiState,
    onRefreshAccount: () -> Unit,
    onOpenJob: (JobId) -> Unit,
    onResumeJob: (JobId) -> Unit,
    onReconcileJob: (JobId) -> Unit,
    onDeleteJob: (JobId) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "Job History & Active Requests",
            style = MaterialTheme.typography.headlineSmall,
        )

        AccountActiveRequestsCard(
            quota = state.activeQuota,
            isRefreshing = state.isRefreshingAccount,
            onRefresh = onRefreshAccount,
        )

        if (!state.statusMessage.isNullOrBlank()) {
            FtBanner(message = state.statusMessage)
        }
        if (!state.errorMessage.isNullOrBlank()) {
            FtBanner(message = state.errorMessage, isError = true)
        }

        if (state.jobs.isEmpty()) {
            FtSurfaceCard {
                FtSectionHeader(
                    title = "No saved jobs yet",
                    subtitle = "Pick an image or load the synthetic sample in the Editor to create a local job checkpoint.",
                )
            }
        } else {
            state.jobs.forEach { job ->
                HistoryJobCard(
                    job = job,
                    onOpen = { onOpenJob(job.id) },
                    onResume = { onResumeJob(job.id) },
                    onReconcile = { onReconcileJob(job.id) },
                    onDelete = { onDeleteJob(job.id) },
                )
            }
        }
    }
}

@Composable
private fun AccountActiveRequestsCard(
    quota: UserQuota?,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    FtSurfaceCard {
        FtSectionHeader(
            title = "Account Active Requests",
            subtitle = "Queried via find_user (X-Fields: username,kudos,concurrency,active_generations). Directly owned tasks only.",
        )

        if (isRefreshing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        if (quota != null) {
            FtKeyValueRow("User Name", quota.username?.takeIf { it.isNotBlank() } ?: "Anonymous#0")
            FtKeyValueRow("Kudos", formatDecimal(quota.kudos, 1))
            FtKeyValueRow("Concurrency", quota.concurrency.toString())
            FtKeyValueRow("Active Image Tasks", quota.activeGenerations.image.size.toString())
            FtKeyValueRow("Active Alchemy Tasks", quota.activeGenerations.alchemy.size.toString())
            val allIds = quota.activeGenerations.image + quota.activeGenerations.alchemy
            if (allIds.isNotEmpty()) {
                Text(
                    text = "IDs: ${allIds.joinToString(", ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            Text(
                text = "Tap Refresh to check your AI Horde kudos, concurrency limit, and active tasks.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FtOutlinedButton(
                label = if (isRefreshing) "Refreshing…" else "Refresh",
                onClick = onRefresh,
                enabled = !isRefreshing,
            )
        }
    }
}

@Composable
private fun HistoryJobCard(
    job: JobRecord,
    onOpen: () -> Unit,
    onResume: () -> Unit,
    onReconcile: () -> Unit,
    onDelete: () -> Unit,
) {
    val completed = job.tiles.values.count {
        it.status == TileStatus.COMPLETED || it.status == TileStatus.BLENDED
    }
    val failed = job.tiles.values.count { it.status == TileStatus.FAILED }
    val pending = job.tiles.values.count { it.status == TileStatus.PENDING }
    val modeLabel = when (val m = job.mode) {
        is UpscaleModeConfig.Alchemist -> "Alchemist · ${m.upscaler.apiName} (${formatScaleFactor(m.scaleFactor)})"
        is UpscaleModeConfig.Img2Img -> "Img2Img · ${m.model} (${formatScaleFactor(m.scaleFactor)})"
    }

    FtSurfaceCard {
        FtSectionHeader(
            title = job.title,
            subtitle = "$modeLabel · ${job.plan.sourceWidth}×${job.plan.sourceHeight} → ${job.plan.outputWidth}×${job.plan.outputHeight} px",
        )
        FtKeyValueRow("Status", job.status.name)
        FtKeyValueRow(
            "Tiles",
            "$completed/${job.plan.totalTiles} done" +
                (if (pending > 0) " · $pending pending" else "") +
                (if (failed > 0) " · $failed failed" else ""),
        )
        FtKeyValueRow("Job ID", job.id.value)

        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FtButton(label = "Open", onClick = onOpen)
            if (job.status == JobStatus.PAUSED || job.status == JobStatus.FAILED || job.status == JobStatus.CANCELLED) {
                FtOutlinedButton(label = "Resume", onClick = onResume)
            }
            if (pending > 0) {
                FtOutlinedButton(label = "Reconcile", onClick = onReconcile)
            }
            FtOutlinedButton(label = "Delete", onClick = onDelete)
        }
    }
}
