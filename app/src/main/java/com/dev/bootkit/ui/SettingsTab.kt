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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.data.model.AppUpdateInfo
import com.dev.bootkit.data.model.ThemePreference
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.data.storage.BootkitStore
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors

private enum class SettingsModal { NONE, REPO, PAT, THEME }

data class SettingsTabState(
    val repo: String,
    val hasPat: Boolean,
    val tokenStatus: String?,
    val tokenChecking: Boolean,
    val notificationsEnabled: Boolean,
    val fcmActive: Boolean,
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
    onOpenChangelog: () -> Unit,
) {
    val context = LocalContext.current
    val sem = LocalBootkitSemanticColors.current
    val bottomClearance = LocalBottomBarPadding.current
    var activeModal by remember { mutableStateOf(SettingsModal.NONE) }

    val notifPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.setNotificationsEnabled(true)
        } else {
            vm.notifyUser("Notification permission denied.")
        }
    }

    val onToggleNotifications: (Boolean) -> Unit = { enabled ->
        if (enabled &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !WorkflowNotifier.hasNotificationPermission(context)
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.setNotificationsEnabled(enabled)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        KitSectionLabel(text = "GitHub")
        KitPanel {
            KitMenuRow(
                title = "Repository",
                subtitle = state.repo,
                leadingIcon = Icons.Rounded.Code,
                onClick = { activeModal = SettingsModal.REPO },
            )
            KitDivider(insetStart = 50.dp)
            KitMenuRow(
                title = "Access token (PAT)",
                subtitle = if (state.hasPat) "Encrypted in Android Keystore" else "Read-only access",
                leadingIcon = Icons.Rounded.Key,
                onClick = { activeModal = SettingsModal.PAT },
                trailing = {
                    KitTag(
                        label = if (state.hasPat) "Saved" else "Unset",
                        containerColor = if (state.hasPat) sem.okContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (state.hasPat) sem.onOkContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }

        KitSectionLabel(text = "Notifications")
        KitPanel {
            KitMenuRow(
                title = "Notifications",
                subtitle = when {
                    !state.notificationsEnabled -> "Workflow completions and app updates"
                    state.fcmActive -> "Workflows & updates · Google FCM"
                    else -> "Workflows & updates · background checks"
                },
                leadingIcon = Icons.Rounded.NotificationsNone,
                onClick = { onToggleNotifications(!state.notificationsEnabled) },
                trailing = {
                    Switch(
                        checked = state.notificationsEnabled,
                        onCheckedChange = onToggleNotifications,
                    )
                },
            )
        }

        KitSectionLabel(text = "Appearance")
        KitPanel {
            KitMenuRow(
                title = "Theme",
                subtitle = "Sumi-Kohaku warm palette",
                leadingIcon = Icons.Rounded.Palette,
                onClick = { activeModal = SettingsModal.THEME },
                trailing = {
                    KitTag(
                        label = state.themePreference.label,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                KitDivider(insetStart = 50.dp)
                KitMenuRow(
                    title = "Dynamic color",
                    subtitle = "Use Android wallpaper Monet colors",
                    leadingIcon = Icons.Rounded.Tonality,
                    onClick = { vm.setDynamicColor(!state.dynamicColor) },
                    trailing = {
                        Switch(
                            checked = state.dynamicColor,
                            onCheckedChange = vm::setDynamicColor,
                        )
                    },
                )
            }
        }

        KitSectionLabel(text = "Application")
        KitPanel {
            val hasUpdate = state.updateInfo?.isUpdateAvailable == true
            val updateSubtitle = when {
                hasUpdate -> "v${state.updateInfo?.latestVersion} ready (${state.updateChannel.label})"
                else -> "v${BuildConfig.VERSION_NAME} · ${state.updateChannel.label} channel"
            }
            KitMenuRow(
                title = "Updates",
                subtitle = updateSubtitle,
                leadingIcon = Icons.Rounded.SystemUpdate,
                onClick = onOpenUpdates,
                trailing = if (hasUpdate) {
                    {
                        KitTag(
                            label = "Update",
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                } else null,
            )
            KitDivider(insetStart = 50.dp)
            KitMenuRow(
                title = "Changelog",
                subtitle = "Release notes for v${BuildConfig.VERSION_NAME} and earlier",
                leadingIcon = Icons.Rounded.Description,
                onClick = onOpenChangelog,
            )
            KitDivider(insetStart = 50.dp)
            KitMenuRow(
                title = "Web hub",
                subtitle = "tekocheng.github.io/kernel-builder",
                leadingIcon = Icons.Rounded.OpenInNew,
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://tekocheng.github.io/kernel-builder/")),
                        )
                    }
                },
            )
        }

        Spacer(Modifier.height(bottomClearance))
    }

    when (activeModal) {
        SettingsModal.NONE -> {}
        SettingsModal.REPO -> {
            var repoDraft by remember(state.repo) { mutableStateOf(state.repo) }
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text("GitHub repository", fontWeight = FontWeight.SemiBold) },
                text = {
                    OutlinedTextField(
                        value = repoDraft,
                        onValueChange = { repoDraft = it },
                        label = { Text("owner/repo") },
                        placeholder = { Text(BootkitStore.DEFAULT_REPO) },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                dismissButton = {
                    TextButton(onClick = { activeModal = SettingsModal.NONE }) { Text("Cancel") }
                },
                confirmButton = {
                    Button(
                        shape = RoundedCornerShape(10.dp),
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
                title = { Text("GitHub access token", fontWeight = FontWeight.SemiBold) },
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
                            shape = RoundedCornerShape(10.dp),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (state.hasPat) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                KitTonalButton(
                                    text = if (state.tokenChecking) "Testing..." else "Test token",
                                    enabled = !state.tokenChecking,
                                    onClick = vm::testSavedPat,
                                )
                                KitQuietButton(
                                    text = "Clear",
                                    color = MaterialTheme.colorScheme.error,
                                    onClick = { vm.savePat("") },
                                )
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
                        shape = RoundedCornerShape(10.dp),
                        onClick = {
                            vm.savePat(patDraft)
                            patDraft = ""
                        },
                        enabled = patDraft.isNotBlank(),
                    ) { Text("Save") }
                },
            )
        }
        SettingsModal.THEME -> {
            AlertDialog(
                onDismissRequest = { activeModal = SettingsModal.NONE },
                title = { Text("Theme", fontWeight = FontWeight.SemiBold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ThemePreference.entries.forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        vm.setThemePreference(mode)
                                        activeModal = SettingsModal.NONE
                                    }
                                    .padding(horizontal = 4.dp),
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
