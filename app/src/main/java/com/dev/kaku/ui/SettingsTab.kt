package com.dev.kaku.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dev.kaku.BuildConfig
import com.dev.kaku.data.model.ThemePreference
import com.dev.kaku.data.parser.ReleaseParser
import com.dev.kaku.data.storage.KakuStore

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(
    state: KakuUiState,
    vm: KakuViewModel,
) {
    val context = LocalContext.current
    var repoDraft by remember(state.repo) { mutableStateOf(state.repo) }
    var patDraft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("GitHub repository", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                OutlinedTextField(
                    value = repoDraft,
                    onValueChange = { repoDraft = it },
                    label = { Text("owner/repo") },
                    placeholder = { Text(KakuStore.DEFAULT_REPO) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { vm.saveRepo(repoDraft) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Save repository")
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("GitHub access token", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    if (state.hasPat) {
                        "A PAT is stored with Android Keystore AES-256-GCM encryption."
                    } else {
                        "Optional for public releases. Required to dispatch, cancel, or rerun workflows."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = patDraft,
                    onValueChange = { patDraft = it },
                    label = { Text("Fine-grained PAT") },
                    placeholder = { Text("github_pat_...") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth(),
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            vm.savePat(patDraft)
                            patDraft = ""
                        },
                        enabled = patDraft.isNotBlank(),
                    ) {
                        Text("Save token")
                    }
                    if (state.hasPat) {
                        OutlinedButton(onClick = vm::testSavedPat, enabled = !state.tokenChecking) {
                            Text(if (state.tokenChecking) "Testing..." else "Test token")
                        }
                        TextButton(onClick = { vm.savePat("") }) {
                            Text("Clear token")
                        }
                    }
                }
                state.tokenStatus?.let { status ->
                    Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Appearance", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ThemePreference.entries.forEach { mode ->
                        FilterChip(
                            selected = state.themePreference == mode,
                            onClick = { vm.setThemePreference(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Dynamic color", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "Use wallpaper colors on Android 12 or newer.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = state.dynamicColor,
                            onCheckedChange = vm::setDynamicColor,
                        )
                    }
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Updates and links", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Kaku v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (state.updateChecking || state.updateDownloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.updateError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                state.updateInfo?.let { info ->
                    when {
                        info.isUpdateAvailable -> {
                            Text(
                                "Update available: v${info.latestVersion} (${ReleaseParser.formatSizeCompact(info.apkSizeBytes)})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                            Button(
                                onClick = { vm.downloadAndInstallUpdate(info) },
                                enabled = !state.updateDownloading,
                            ) {
                                Text(if (state.updateDownloading) "Downloading..." else "Install update")
                            }
                        }
                        info.isNewerTagWithoutApk -> {
                            Text(
                                "Tag v${info.latestVersion} exists without an APK asset yet.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        else -> {
                            Text(
                                "You are on the latest release (v${info.latestVersion}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = vm::checkAppUpdate, enabled = !state.updateChecking) {
                        Text(if (state.updateChecking) "Checking..." else "Check for updates")
                    }
                    TextButton(
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://tekocheng.github.io/kernel-builder/")),
                                )
                            }
                        },
                    ) {
                        Text("Open web hub")
                    }
                }
            }
        }
    }
}
