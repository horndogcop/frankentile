// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.feature.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.hordeslop.frankentile.ui.design.FtButton

/**
 * Stage 1 compiling stub for the Editor workspace. Full interactive canvas, tile inspector,
 * Pause/Cancel controls, split-wipe loupe, heatmap, and export sheet land in Stage 5.
 */
@Composable
fun EditorScreen(
    onPickImage: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = "FrankenTile Editor",
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            text = "Import an image or launch the synthetic sample grid (Stage 5).",
            style = MaterialTheme.typography.bodyMedium,
        )
        FtButton(label = "Pick Image", onClick = onPickImage)
    }
}
