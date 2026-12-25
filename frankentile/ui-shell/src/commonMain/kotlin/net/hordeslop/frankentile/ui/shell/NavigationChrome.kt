// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import net.hordeslop.frankentile.core.model.NavigationLayoutMode
import net.hordeslop.frankentile.core.model.UserQuota
import net.hordeslop.frankentile.ui.design.displayLabel
import net.hordeslop.frankentile.ui.design.formatDecimal

private enum class EffectiveChromeMode {
    BOTTOM_BAR,
    TOP_TABS,
    NAV_RAIL,
    MENU_DRIVEN,
}

@Composable
fun FrankenTileNavigationShell(
    destination: FrankenTileDestination,
    layoutMode: NavigationLayoutMode,
    hasStoredApiKey: Boolean,
    verifiedQuota: UserQuota?,
    isVerifyingApiKey: Boolean,
    onSelectDestination: (FrankenTileDestination) -> Unit,
    onSelectLayoutMode: (NavigationLayoutMode) -> Unit,
    onOpenApiKeyDialog: () -> Unit,
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val showLayoutSwitcherInHeader = maxWidth >= 520.dp
        val effectiveMode = when (layoutMode) {
            NavigationLayoutMode.ADAPTIVE -> when {
                maxWidth < 600.dp -> EffectiveChromeMode.BOTTOM_BAR
                maxWidth < 840.dp -> EffectiveChromeMode.TOP_TABS
                else -> EffectiveChromeMode.NAV_RAIL
            }
            NavigationLayoutMode.TOP_TABS -> EffectiveChromeMode.TOP_TABS
            NavigationLayoutMode.BOTTOM_BAR -> EffectiveChromeMode.BOTTOM_BAR
            NavigationLayoutMode.MENU_DRIVEN -> EffectiveChromeMode.MENU_DRIVEN
        }

        when (effectiveMode) {
            EffectiveChromeMode.BOTTOM_BAR -> {
                Scaffold(
                    topBar = {
                        ShellHeaderBar(
                            layoutMode = layoutMode,
                            showMenuButton = false,
                            showLayoutSwitcher = showLayoutSwitcherInHeader,
                            hasStoredApiKey = hasStoredApiKey,
                            verifiedQuota = verifiedQuota,
                            isVerifyingApiKey = isVerifyingApiKey,
                            onOpenMenu = {},
                            onSelectLayoutMode = onSelectLayoutMode,
                            onOpenApiKeyDialog = onOpenApiKeyDialog,
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            FrankenTileDestination.entries.forEach { target ->
                                NavigationBarItem(
                                    selected = destination == target,
                                    onClick = { onSelectDestination(target) },
                                    icon = { Text(target.label.first().toString()) },
                                    label = { Text(target.label) },
                                )
                            }
                        }
                    },
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        content()
                    }
                }
            }

            EffectiveChromeMode.TOP_TABS -> {
                Scaffold(
                    topBar = {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            ShellHeaderBar(
                                layoutMode = layoutMode,
                                showMenuButton = false,
                                showLayoutSwitcher = showLayoutSwitcherInHeader,
                                hasStoredApiKey = hasStoredApiKey,
                                verifiedQuota = verifiedQuota,
                                isVerifyingApiKey = isVerifyingApiKey,
                                onOpenMenu = {},
                                onSelectLayoutMode = onSelectLayoutMode,
                                onOpenApiKeyDialog = onOpenApiKeyDialog,
                            )
                            TabRow(selectedTabIndex = destination.ordinal) {
                                FrankenTileDestination.entries.forEach { target ->
                                    Tab(
                                        selected = destination == target,
                                        onClick = { onSelectDestination(target) },
                                        text = {
                                            Text(
                                                text = target.label,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    },
                ) { innerPadding ->
                    Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                        content()
                    }
                }
            }

            EffectiveChromeMode.NAV_RAIL -> {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier.fillMaxHeight(),
                        ) {
                            FrankenTileDestination.entries.forEach { target ->
                                NavigationRailItem(
                                    selected = destination == target,
                                    onClick = { onSelectDestination(target) },
                                    icon = { Text(target.label.first().toString()) },
                                    label = { Text(target.label) },
                                )
                            }
                            Spacer(modifier = Modifier.weight(1f))
                            NavigationRailItem(
                                selected = false,
                                onClick = onOpenApiKeyDialog,
                                icon = { Text("K") },
                                label = { Text("Key") },
                            )
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.outline,
                            modifier = Modifier.fillMaxHeight().widthIn(min = 1.dp, max = 1.dp),
                        ) {}
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .navigationBarsPadding(),
                        ) {
                            ShellHeaderBar(
                                layoutMode = layoutMode,
                                showMenuButton = false,
                                showLayoutSwitcher = showLayoutSwitcherInHeader,
                                hasStoredApiKey = hasStoredApiKey,
                                verifiedQuota = verifiedQuota,
                                isVerifyingApiKey = isVerifyingApiKey,
                                onOpenMenu = {},
                                onSelectLayoutMode = onSelectLayoutMode,
                                onOpenApiKeyDialog = onOpenApiKeyDialog,
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                content()
                            }
                        }
                    }
                }
            }

            EffectiveChromeMode.MENU_DRIVEN -> {
                val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
                val drawerScope = rememberCoroutineScope()

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    gesturesEnabled = drawerState.isOpen,
                    drawerContent = {
                        ModalDrawerSheet(modifier = Modifier.widthIn(max = 300.dp)) {
                            Column(
                                modifier = Modifier
                                    .statusBarsPadding()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "FrankenTile",
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Text(
                                    text = accountBadgeText(
                                        hasStoredApiKey = hasStoredApiKey,
                                        verifiedQuota = verifiedQuota,
                                        isVerifyingApiKey = isVerifyingApiKey,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                            Spacer(modifier = Modifier.padding(top = 4.dp))
                            FrankenTileDestination.entries.forEach { target ->
                                NavigationDrawerItem(
                                    label = { Text(target.label) },
                                    selected = destination == target,
                                    onClick = {
                                        onSelectDestination(target)
                                        drawerScope.launch { drawerState.close() }
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                                )
                            }
                            NavigationDrawerItem(
                                label = { Text("API Key & Account") },
                                selected = false,
                                onClick = {
                                    drawerScope.launch { drawerState.close() }
                                    onOpenApiKeyDialog()
                                },
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Text(
                                text = "Interface Layout",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            )
                            NavigationLayoutMode.entries.forEach { mode ->
                                NavigationDrawerItem(
                                    label = { Text(mode.displayLabel()) },
                                    selected = layoutMode == mode,
                                    onClick = {
                                        onSelectLayoutMode(mode)
                                        drawerScope.launch { drawerState.close() }
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
                                )
                            }
                            Spacer(modifier = Modifier.navigationBarsPadding().padding(bottom = 8.dp))
                        }
                    },
                ) {
                    Scaffold(
                        topBar = {
                            ShellHeaderBar(
                                layoutMode = layoutMode,
                                showMenuButton = true,
                                showLayoutSwitcher = showLayoutSwitcherInHeader,
                                hasStoredApiKey = hasStoredApiKey,
                                verifiedQuota = verifiedQuota,
                                isVerifyingApiKey = isVerifyingApiKey,
                                onOpenMenu = { drawerScope.launch { drawerState.open() } },
                                onSelectLayoutMode = onSelectLayoutMode,
                                onOpenApiKeyDialog = onOpenApiKeyDialog,
                            )
                        },
                    ) { innerPadding ->
                        Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                            content()
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShellHeaderBar(
    layoutMode: NavigationLayoutMode,
    showMenuButton: Boolean,
    showLayoutSwitcher: Boolean,
    hasStoredApiKey: Boolean,
    verifiedQuota: UserQuota?,
    isVerifyingApiKey: Boolean,
    onOpenMenu: () -> Unit,
    onSelectLayoutMode: (NavigationLayoutMode) -> Unit,
    onOpenApiKeyDialog: () -> Unit,
) {
    var layoutMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (showMenuButton) {
                OutlinedButton(
                    onClick = onOpenMenu,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Text("Menu", style = MaterialTheme.typography.labelLarge)
                }
            }

            Text(
                text = "FrankenTile",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            Spacer(modifier = Modifier.weight(1f))

            if (showLayoutSwitcher) {
                Box {
                    OutlinedButton(
                        onClick = { layoutMenuExpanded = true },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        Text(
                            text = "Layout: ${layoutMode.displayLabel()}",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    DropdownMenu(
                        expanded = layoutMenuExpanded,
                        onDismissRequest = { layoutMenuExpanded = false },
                    ) {
                        NavigationLayoutMode.entries.forEach { mode ->
                            val prefix = if (layoutMode == mode) "✓ " else ""
                            DropdownMenuItem(
                                text = { Text("$prefix${mode.displayLabel()}") },
                                onClick = {
                                    layoutMenuExpanded = false
                                    onSelectLayoutMode(mode)
                                },
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onOpenApiKeyDialog,
                shape = RoundedCornerShape(8.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = accountBadgeText(
                        hasStoredApiKey = hasStoredApiKey,
                        verifiedQuota = verifiedQuota,
                        isVerifyingApiKey = isVerifyingApiKey,
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun accountBadgeText(
    hasStoredApiKey: Boolean,
    verifiedQuota: UserQuota?,
    isVerifyingApiKey: Boolean,
): String = when {
    isVerifyingApiKey -> "Checking Key…"
    verifiedQuota != null -> {
        val name = verifiedQuota.username?.takeIf { it.isNotBlank() } ?: "Anonymous#0"
        "$name · ${formatDecimal(verifiedQuota.kudos, 1)} kudos"
    }
    hasStoredApiKey -> "API Key (Validate)"
    else -> "API Key: Anonymous"
}
