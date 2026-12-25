// SPDX-License-Identifier: Apache-2.0 OR Unlicense

package net.hordeslop.frankentile.ui.shell

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import net.hordeslop.frankentile.core.model.AppSettings
import net.hordeslop.frankentile.core.model.UserQuota
import net.hordeslop.frankentile.ui.design.FtBanner
import net.hordeslop.frankentile.ui.design.FtButton
import net.hordeslop.frankentile.ui.design.FtKeyValueRow
import net.hordeslop.frankentile.ui.design.FtLabeledField
import net.hordeslop.frankentile.ui.design.FtOutlinedButton
import net.hordeslop.frankentile.ui.design.FtSectionHeader
import net.hordeslop.frankentile.ui.design.formatDecimal

@Composable
fun ApiKeyDialog(
    initialKey: String,
    hasStoredApiKey: Boolean,
    verifiedQuota: UserQuota?,
    isVerifying: Boolean,
    statusMessage: String?,
    errorMessage: String?,
    onValidateAndSave: (String) -> Unit,
    onUseAnonymous: () -> Unit,
    onDismiss: () -> Unit,
) {
    var keyDraft by remember(initialKey) { mutableStateOf(initialKey) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().widthIn(max = 520.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
            Column(
                modifier = Modifier
                    .padding(18.dp)
                    .pointerInput(Unit) {
                        detectTapGestures(onTap = {
                            focusManager.clearFocus()
                            keyboardController?.hide()
                        })
                    },
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FtSectionHeader(
                    title = "AI Horde API Key",
                    subtitle = "Enter your personal AI Horde API key to validate your account name and kudos balance, or leave blank for anonymous access (0000000000).",
                )

                FtLabeledField(
                    label = "API Key",
                    value = keyDraft,
                    onValueChange = { keyDraft = it },
                    placeholder = if (hasStoredApiKey) "Stored key loaded" else AppSettings.ANONYMOUS_API_KEY,
                    isPassword = true,
                )

                if (isVerifying) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                if (!statusMessage.isNullOrBlank()) {
                    FtBanner(message = statusMessage)
                }
                if (!errorMessage.isNullOrBlank()) {
                    FtBanner(message = errorMessage, isError = true)
                }

                verifiedQuota?.let { quota ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FtKeyValueRow(
                                label = "User Name",
                                value = quota.username?.takeIf { it.isNotBlank() } ?: "Anonymous#0",
                            )
                            FtKeyValueRow(
                                label = "Kudos Balance",
                                value = formatDecimal(quota.kudos, 1),
                            )
                            FtKeyValueRow(
                                label = "Concurrency",
                                value = quota.concurrency.toString(),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FtButton(
                        label = if (isVerifying) "Validating…" else "Validate & Save",
                        onClick = { onValidateAndSave(keyDraft) },
                        enabled = !isVerifying,
                    )
                    FtOutlinedButton(
                        label = "Use Anonymous",
                        onClick = {
                            keyDraft = ""
                            onUseAnonymous()
                        },
                        enabled = !isVerifying,
                    )
                    FtOutlinedButton(
                        label = "Close",
                        onClick = onDismiss,
                    )
                }
            }
        }
    }
}
