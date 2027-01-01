package com.dev.bootkit.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.data.model.AppUpdateInfo
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.ThemePreference
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.data.storage.BootkitStore

private enum class SettingsModal { NONE, REPO, PAT, WORKFLOW_NOTIF, UPDATE_NOTIF, THEME }

data class SettingsTabState(
    val repo: String,
    val hasPat: Boolean,
    val tokenStatus: String?,
    val tokenChecking: Boolean,
    val workflowNotifyMode: NotifyMode,
    val updateNotifyMode: NotifyMode,
    val themePreference: ThemePreference,
    val dynamicColor: Boolean,
    val updateInfo: AppUpdateInfo?,
    val updateChannel: UpdateChannel,
)

@Composable
fun SettingsTab(
    state: SettingsTabState,
    vm: BootkitViewModel,
    onOpenUpdates: () -> Unit,
) {
    val context = LocalContext.current
    var activeModal by remember { mutableStateOf(SettingsModal.NONE) }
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
            .padding(bottom = 16.dp),
    ) {
        SectionLabel("GitHub")
        MenuRow(
            title = "Repository",
            subtitle = state.repo,
            onClick = { activeModal = SettingsModal.REPO },
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(
            title = "Access token (PAT)",
            subtitle = if (state.hasPat) "Saved in Android Keystore" else "Not set (read-only)",
            onClick = { activeModal = SettingsModal.PAT },
        )

        SectionLabel("Notifications")
        MenuRow(
            title = "Workflow alerts",
            subtitle = state.workflowNotifyMode.label,
            onClick = { activeModal = SettingsModal.WORKFLOW_NOTIF },
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(
            title = "App update alerts",
            subtitle = state.updateNotifyMode.label,
            onClick = { activeModal = SettingsModal.UPDATE_NOTIF },
        )

        SectionLabel("Appearance")
        MenuRow(
            title = "Theme",
            subtitle = state.themePreference.label,
            onClick = { activeModal = SettingsModal.THEME },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
            MenuRow(
                title = "Dynamic color",
                subtitle = "Match wallpaper colors",
                onClick = { vm.setDynamicColor(!state.dynamicColor) },
                trailing = {
                    Switch(
                        checked = state.dynamicColor,
                        onCheckedChange = vm::setDynamicColor,
                    )
                },
            )
        }

        SectionLabel("App")
        val updateSubtitle = when {
            state.updateInfo?.isUpdateAvailable == true ->
                "Update available: v${state.updateInfo.latestVersion} (${state.updateChannel.label})"
            else -> "v${BuildConfig.VERSION_NAME} · ${state.updateChannel.label} channel"
        }
        MenuRow(
            title = "Updates",
            subtitle = updateSubtitle,
            onClick = onOpenUpdates,
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(
            title = "Web hub",
            subtitle = "tekocheng.github.io/kernel-builder",
            onClick = {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://tekocheng.github.io/kernel-builder/")),
                    )
                }
            },
        )
    }

    when (activeModal) {
        SettingsModal.NONE -> {}
        SettingsModal.REPO -> {
            var repoDraft by remember(state.repo) { mutableStateOf(state.repo) }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text("GitHub repository") },
                text = {
                    OutlinedTextField(
                        value = repoDraft,
                        onValueChange = { repoDraft = it },
                        label = { Text("owner/repo") },
                        placeholder = { Text(BootkitStore.DEFAULT_REPO) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                dismissButton = {
                    TextButton(onClick = { activeModal = SettingsModal.NONE }) { Text("Cancel") }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            vm.saveRepo(repoDraft)
                            activeModal = SettingsModal.NONE
                        },
                    ) { Text("Save") }
                },
            )
        }
        SettingsModal.PAT -> {
            var patDraft by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text("GitHub access token") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Stored with Android Keystore AES-256-GCM. Grant Actions: Read & write for workflows, and Contents: Read & write to delete releases.",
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
                        if (state.hasPat) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = vm::testSavedPat, enabled = !state.tokenChecking) {
                                    Text(if (state.tokenChecking) "Testing..." else "Test")
                                }
                                TextButton(onClick = { vm.savePat("") }) {
                                    Text("Clear", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        state.tokenStatus?.let { status ->
                            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { activeModal = SettingsModal.NONE }) { Text("Close") }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            vm.savePat(patDraft)
                            patDraft = ""
                        },
                        enabled = patDraft.isNotBlank(),
                    ) { Text("Save") }
                },
            )
        }
        SettingsModal.WORKFLOW_NOTIF -> {
            NotifyModeDialog(
                title = "Workflow alerts",
                selected = state.workflowNotifyMode,
                descriptionOf = { mode ->
                    when (mode) {
                        NotifyMode.OFF -> "Do not post workflow completion notifications."
                        NotifyMode.FOREGROUND -> "Notify while Bootkit is open and runs are active."
                        NotifyMode.ALWAYS -> "Foreground alerts plus 15-minute WorkManager checks."
                    }
                },
                onSelect = { mode ->
                    activeModal = SettingsModal.NONE
                    runWithNotificationPermission("WF", mode) { vm.setWorkflowNotifyMode(mode) }
                },
                onDismiss = { activeModal = SettingsModal.NONE },
            )
        }
        SettingsModal.UPDATE_NOTIF -> {
            NotifyModeDialog(
                title = "App update alerts",
                selected = state.updateNotifyMode,
                descriptionOf = { mode ->
                    when (mode) {
                        NotifyMode.OFF -> "Do not post app update notifications."
                        NotifyMode.FOREGROUND -> "Check when Bootkit opens."
                        NotifyMode.ALWAYS -> "Check on launch and every 6 hours via WorkManager."
                    }
                },
                onSelect = { mode ->
                    activeModal = SettingsModal.NONE
                    runWithNotificationPermission("UP", mode) { vm.setUpdateNotifyMode(mode) }
                },
                onDismiss = { activeModal = SettingsModal.NONE },
            )
        }
        SettingsModal.THEME -> {
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text("Theme") },
                text = {
                    Column {
                        ThemePreference.entries.forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        vm.setThemePreference(mode)
                                        activeModal = SettingsModal.NONE
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RadioButton(
                                    selected = state.themePreference == mode,
                                    onClick = {
                                        vm.setThemePreference(mode)
                                        activeModal = SettingsModal.NONE
                                    },
                                )
                                Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = { activeModal = SettingsModal.NONE }) { Text("Close") }
                },
            )
        }
    }
}

@Composable
private fun NotifyModeDialog(
    title: String,
    selected: NotifyMode,
    descriptionOf: (NotifyMode) -> String,
    onSelect: (NotifyMode) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                NotifyMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(mode) }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(
                            selected = selected == mode,
                            onClick = { onSelect(mode) },
                        )
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                descriptionOf(mode),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}
