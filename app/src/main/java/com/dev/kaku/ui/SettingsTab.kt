package com.dev.kaku.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dev.kaku.BuildConfig
import com.dev.kaku.data.model.NotifyMode
import com.dev.kaku.data.model.ThemePreference
import com.dev.kaku.data.model.UpdateChannel
import com.dev.kaku.data.notify.WorkflowNotifier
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
    var pendingPermTarget by rememberSaveable { mutableStateOf<String?>(null) }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val encoded = pendingPermTarget
        pendingPermTarget = null
        if (granted && encoded != null) {
            val (scope, modeName) = encoded.split(':', limit = 2).let {
                if (it.size == 2) it[0] to it[1] else "" to ""
            }
            val mode = NotifyMode.entries.firstOrNull { it.name == modeName }
            if (mode != null) {
                when (scope) {
                    "WF" -> vm.setWorkflowNotifyMode(mode)
                    "UP" -> vm.setUpdateNotifyMode(mode)
                }
            }
        } else if (!granted) {
            vm.notifyUser("Notification permission denied.")
        }
    }

    val runWithNotificationPermission: (scope: String, mode: NotifyMode, action: () -> Unit) -> Unit = { scope, mode, action ->
        if (mode != NotifyMode.OFF &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !WorkflowNotifier.hasNotificationPermission(context)
        ) {
            pendingPermTarget = "$scope:${mode.name}"
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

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
                        "Stored with Android Keystore AES-256-GCM encryption. Grant Contents: Read & write to delete releases."
                    } else {
                        "Optional for public reads. Required for Actions (Actions: Read & write) and deleting releases (Contents: Read & write)."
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
                Text("Workflow notifications", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    when (state.workflowNotifyMode) {
                        NotifyMode.OFF -> "Do not post workflow completion notifications."
                        NotifyMode.FOREGROUND -> "Notify while Kaku is open and runs are active."
                        NotifyMode.ALWAYS -> "Notify in foreground and check in background via WorkManager."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NotifyMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.workflowNotifyMode == mode,
                            onClick = {
                                runWithNotificationPermission("WF", mode) { vm.setWorkflowNotifyMode(mode) }
                            },
                            label = { Text(mode.label) },
                        )
                    }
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
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Update channel", style = MaterialTheme.typography.labelLarge)
                Text(
                    state.updateChannel.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UpdateChannel.entries.forEach { ch ->
                        FilterChip(
                            selected = state.updateChannel == ch,
                            onClick = { vm.setUpdateChannel(ch) },
                            label = { Text(ch.label) },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Update notifications", style = MaterialTheme.typography.labelLarge)
                Text(
                    when (state.updateNotifyMode) {
                        NotifyMode.OFF -> "Do not post app update notifications."
                        NotifyMode.FOREGROUND -> "Check when Kaku opens and notify if an update is found."
                        NotifyMode.ALWAYS -> "Check when Kaku opens and every 6 hours via WorkManager."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    NotifyMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.updateNotifyMode == mode,
                            onClick = {
                                runWithNotificationPermission("UP", mode) { vm.setUpdateNotifyMode(mode) }
                            },
                            label = { Text(mode.label) },
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (state.updateChecking || state.updateDownloading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                state.updateError?.let { err ->
                    Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                state.updateInfo?.let { info ->
                    when {
                        info.isUpdateAvailable -> {
                            val kind = if (info.isPrerelease) "CI pre-release" else "Stable"
                            val hasSha = info.expectedSha256.length == 64
                            Text(
                                "Update available: v${info.latestVersion} ($kind, ${ReleaseParser.formatSizeCompact(info.apkSizeBytes)})",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                            )
                            if (!hasSha) {
                                Text(
                                    "SHA-256 checksum missing for this release; install disabled.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            Button(
                                onClick = { vm.downloadAndInstallUpdate(info) },
                                enabled = !state.updateDownloading && hasSha,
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
                                "You are up to date on ${state.updateChannel.label} (v${info.latestVersion}).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.checkAppUpdate() }, enabled = !state.updateChecking) {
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
