// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.feature.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.hordeslop.frankentile.core.horde.HordeModelCompatibility
import net.hordeslop.frankentile.core.model.HordeModelInfo
import net.hordeslop.frankentile.ui.design.FtOutlinedButton

private const val INITIAL_DROPDOWN_LIMIT = 60

@Composable
internal fun SearchableI2iModelDropdown(
    selectedModelName: String,
    allModels: List<HordeModelInfo>,
    isLoadingModels: Boolean,
    onSelectModel: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val i2iModels = remember(allModels) {
        HordeModelCompatibility.filterImg2ImgSupported(allModels)
    }
    val excludedCount = (allModels.size - i2iModels.size).coerceAtLeast(0)
    val selectedInfo = remember(i2iModels, selectedModelName) {
        i2iModels.firstOrNull { it.name == selectedModelName }
    }

    var expanded by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var showAllMatches by remember { mutableStateOf(false) }
    var anchorWidthPx by remember { mutableIntStateOf(0) }

    val filteredModels = remember(i2iModels, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) {
            i2iModels
        } else {
            i2iModels.filter { model ->
                model.name.lowercase().contains(q) ||
                    (model.baseline?.lowercase()?.contains(q) == true) ||
                    HordeModelCompatibility.formatBaselineLabel(model.baseline).lowercase().contains(q) ||
                    (model.style?.lowercase()?.contains(q) == true)
            }
        }
    }
    val visibleModels = remember(filteredModels, showAllMatches) {
        if (showAllMatches || filteredModels.size <= INITIAL_DROPDOWN_LIMIT) {
            filteredModels
        } else {
            filteredModels.take(INITIAL_DROPDOWN_LIMIT)
        }
    }

    val density = LocalDensity.current
    val menuWidth = with(density) { anchorWidthPx.toDp().coerceAtLeast(280.dp) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { anchorWidthPx = it.width },
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .clickable {
                    showAllMatches = false
                    expanded = true
                }
                .semantics {
                    contentDescription = "Select i2i model, current: $selectedModelName"
                },
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(
                width = if (expanded) 1.5.dp else 1.dp,
                color = if (expanded) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
            ),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val headerCaption = when {
                        isLoadingModels -> "i2i Model · loading active models…"
                        i2iModels.isNotEmpty() -> "i2i Model · ${i2iModels.size} compatible"
                        else -> "i2i Model · tap Refresh Models to load"
                    }
                    Text(
                        text = headerCaption,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = selectedModelName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selectedInfo != null) {
                        val baselineLabel = HordeModelCompatibility.formatBaselineLabel(selectedInfo.baseline)
                        val resLabel = selectedInfo.nativeResolution?.let { " · ${it}px" } ?: ""
                        val nsfwLabel = if (selectedInfo.nsfw) " · NSFW" else ""
                        Text(
                            text = "${selectedInfo.workerCount}w · $baselineLabel$resLabel$nsfwLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = if (expanded) "▴" else "▾",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.width(menuWidth),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = {
                        searchQuery = it
                        showAllMatches = false
                    },
                    label = { Text("Search i2i models") },
                    placeholder = { Text("Name, SDXL, SD 1.5, Flux…") },
                    singleLine = true,
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            TextButton(onClick = {
                                searchQuery = ""
                                showAllMatches = false
                            }) {
                                Text("Clear")
                            }
                        }
                    } else {
                        null
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                val countSummary = when {
                    isLoadingModels && i2iModels.isEmpty() -> "Fetching models from AI Horde & models.aihorde.net…"
                    i2iModels.isEmpty() -> "No loaded models yet. Type a model name or refresh."
                    else -> buildString {
                        append("Showing ${filteredModels.size} of ${i2iModels.size} i2i models")
                        if (excludedCount > 0) append(" ($excludedCount non-i2i hidden)")
                    }
                }
                Text(
                    text = countSummary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (visibleModels.isEmpty() && searchQuery.isBlank()) {
                    Text(
                        text = if (isLoadingModels) "Loading…" else "No compatible i2i models loaded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }

                visibleModels.forEach { model ->
                    val isSelected = model.name == selectedModelName
                    val rowBg = if (isSelected) {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                    } else {
                        MaterialTheme.colorScheme.surface.copy(alpha = 0f)
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(rowBg)
                            .clickable {
                                onSelectModel(model.name)
                                expanded = false
                                searchQuery = ""
                            }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = model.name,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            Text(
                                text = "${model.workerCount}w",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        val meta = buildList {
                            add(HordeModelCompatibility.formatBaselineLabel(model.baseline))
                            model.nativeResolution?.let { add("${it}px") }
                            if (model.nsfw) add("NSFW")
                            HordeModelCompatibility.formatRequirementsSummary(model.requirements)?.let(::add)
                        }.joinToString(" · ")
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (!showAllMatches && filteredModels.size > INITIAL_DROPDOWN_LIMIT) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        FtOutlinedButton(
                            label = "Show all ${filteredModels.size} matches",
                            onClick = { showAllMatches = true },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                val customCandidate = searchQuery.trim()
                if (customCandidate.isNotEmpty() && i2iModels.none { it.name.equals(customCandidate, ignoreCase = true) }) {
                    HorizontalDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectModel(customCandidate)
                                expanded = false
                                searchQuery = ""
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Use custom model \"$customCandidate\"",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}
