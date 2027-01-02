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
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tonality
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.data.model.AppUpdateInfo
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.PushServiceType
import com.dev.bootkit.data.model.PushStatusSnapshot
import com.dev.bootkit.data.model.ThemePreference
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.data.storage.BootkitStore
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors

private enum class SettingsModal { NONE, REPO, PAT, PUSH_SERVICE, WORKFLOW_NOTIF, UPDATE_NOTIF, THEME }

data class SettingsTabState(
    val repo: String,
    val hasPat: Boolean,
    val tokenStatus: String?,
    val tokenChecking: Boolean,
    val workflowNotifyMode: NotifyMode,
    val updateNotifyMode: NotifyMode,
    val pushStatus: PushStatusSnapshot,
    val pushSyncing: Boolean,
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
            val ps = state.pushStatus
            val pushBadgeLabel = when (ps.resolvedType) {
                PushServiceType.GOOGLE_FCM -> if (ps.relayRegistered) "FCM" else "FCM setup"
                PushServiceType.UNIFIED_PUSH -> if (ps.relayRegistered) "UnifiedPush" else "UP setup"
                else -> "Polling"
            }
            val pushSubtitle = when {
                ps.relayRegistered -> "${ps.selectedType.label} -> ${ps.resolvedType.label} (active)"
                ps.selectedType == PushServiceType.AUTO -> "Auto -> ${ps.resolvedType.label}"
                ps.selectedType != ps.resolvedType -> "${ps.selectedType.label} unavailable -> ${ps.resolvedType.label}"
                else -> ps.resolvedType.label
            }
            KitMenuRow(
                title = "Push service",
                subtitle = pushSubtitle,
                leadingIcon = Icons.Rounded.NotificationsActive,
                onClick = {
                    vm.refreshPushStatus()
                    activeModal = SettingsModal.PUSH_SERVICE
                },
                trailing = {
                    KitTag(
                        label = pushBadgeLabel,
                        containerColor = if (ps.relayRegistered) sem.okContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = if (ps.relayRegistered) sem.onOkContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
            KitDivider(insetStart = 50.dp)
            KitMenuRow(
                title = "Workflow alerts",
                subtitle = when (state.workflowNotifyMode) {
                    NotifyMode.OFF -> "Disabled"
                    NotifyMode.FOREGROUND -> "While app is open"
                    NotifyMode.ALWAYS -> "Foreground + 15m background poll"
                },
                leadingIcon = Icons.Rounded.NotificationsNone,
                onClick = { activeModal = SettingsModal.WORKFLOW_NOTIF },
                trailing = {
                    KitTag(
                        label = state.workflowNotifyMode.label,
                        containerColor = if (state.workflowNotifyMode == NotifyMode.OFF) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = if (state.workflowNotifyMode == NotifyMode.OFF) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                },
            )
            KitDivider(insetStart = 50.dp)
            KitMenuRow(
                title = "App update alerts",
                subtitle = when (state.updateNotifyMode) {
                    NotifyMode.OFF -> "Disabled"
                    NotifyMode.FOREGROUND -> "Check on launch"
                    NotifyMode.ALWAYS -> "Launch + 6h background check"
                },
                leadingIcon = Icons.Rounded.SystemUpdate,
                onClick = { activeModal = SettingsModal.UPDATE_NOTIF },
                trailing = {
                    KitTag(
                        label = state.updateNotifyMode.label,
                        containerColor = if (state.updateNotifyMode == NotifyMode.OFF) {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        contentColor = if (state.updateNotifyMode == NotifyMode.OFF) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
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
        SettingsModal.PUSH_SERVICE -> {
            PushServiceSheet(
                status = state.pushStatus,
                syncing = state.pushSyncing,
                onSelectType = vm::setPushServiceType,
                onSelectDistributor = vm::selectUnifiedPushDistributor,
                onSaveAndSync = vm::savePushRelayConfig,
                onClearSecret = vm::clearPushRelaySecret,
                onTestPush = vm::sendTestPush,
                onDismiss = { activeModal = SettingsModal.NONE },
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun PushServiceSheet(
    status: PushStatusSnapshot,
    syncing: Boolean,
    onSelectType: (PushServiceType) -> Unit,
    onSelectDistributor: (String) -> Unit,
    onSaveAndSync: (relayUrl: String, relaySecret: String) -> Unit,
    onClearSecret: () -> Unit,
    onTestPush: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sem = LocalBootkitSemanticColors.current
    var urlDraft by remember(status.relayUrl) { mutableStateOf(status.relayUrl) }
    var secretDraft by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    "Push service type",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Active transport: ${status.resolvedType.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            KitPanel(loading = syncing) {
                PushServiceType.entries.forEachIndexed { idx, type ->
                    if (idx > 0) KitDivider(insetStart = 50.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 56.dp)
                            .clickable { onSelectType(type) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(
                            selected = status.selectedType == type,
                            onClick = { onSelectType(type) },
                        )
                        Column(modifier = Modifier.padding(top = 8.dp, end = 8.dp)) {
                            Text(type.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                type.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            KitPanel {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Device capabilities",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        KitTag(
                            label = if (status.gmsAvailable) "GMS available" else "No GMS",
                            containerColor = if (status.gmsAvailable) sem.okContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (status.gmsAvailable) sem.onOkContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        KitTag(
                            label = if (status.firebaseConfigured) "Firebase ready" else "Firebase not bundled",
                            containerColor = if (status.firebaseConfigured) sem.okContainer else sem.warningContainer,
                            contentColor = if (status.firebaseConfigured) sem.onOkContainer else sem.onWarningContainer,
                        )
                        KitTag(
                            label = if (status.unifiedPushDistributors.isNotEmpty()) {
                                "UnifiedPush (${status.unifiedPushDistributors.size})"
                            } else {
                                "No UnifiedPush app"
                            },
                            containerColor = if (status.unifiedPushDistributors.isNotEmpty()) sem.okContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                            contentColor = if (status.unifiedPushDistributors.isNotEmpty()) sem.onOkContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (status.unifiedPushDistributors.isNotEmpty() &&
                        (status.selectedType == PushServiceType.UNIFIED_PUSH || status.resolvedType == PushServiceType.UNIFIED_PUSH)
                    ) {
                        Text(
                            "UnifiedPush distributor",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            status.unifiedPushDistributors.forEach { pkg ->
                                FilterChip(
                                    selected = status.selectedUnifiedPushDistributor == pkg,
                                    onClick = { onSelectDistributor(pkg) },
                                    shape = RoundedCornerShape(10.dp),
                                    label = { Text(pkg, style = MaterialTheme.typography.labelSmall) },
                                )
                            }
                        }
                    }
                    if (status.registeredTokenPreview.isNotBlank()) {
                        Text(
                            "Endpoint: ${status.registeredTokenPreview}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (status.selectedType != PushServiceType.IN_APP) {
                if (status.lastError.isNotBlank()) {
                    KitNoticeBanner(
                        message = status.lastError,
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                KitPanel {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "Push relay (Cloudflare Worker)",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        OutlinedTextField(
                            value = urlDraft,
                            onValueChange = { urlDraft = it },
                            label = { Text("Relay URL") },
                            placeholder = { Text("https://tekocheng-lab.<sub...>.workers.dev") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = secretDraft,
                            onValueChange = { secretDraft = it },
                            label = { Text(if (status.hasRelaySecret) "Relay secret (saved; enter to replace)" else "Relay secret") },
                            placeholder = { Text("BOOTKIT_PUSH_SECRET") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KitPrimaryButton(
                                text = if (syncing) "Syncing..." else "Save & sync",
                                enabled = !syncing && urlDraft.isNotBlank() && (secretDraft.isNotBlank() || status.hasRelaySecret),
                                onClick = {
                                    onSaveAndSync(urlDraft, secretDraft)
                                    secretDraft = ""
                                },
                            )
                            KitTonalButton(
                                text = "Test push",
                                enabled = !syncing && status.relayRegistered,
                                onClick = onTestPush,
                            )
                            if (status.hasRelaySecret) {
                                KitQuietButton(
                                    text = "Clear secret",
                                    color = MaterialTheme.colorScheme.error,
                                    onClick = onClearSecret,
                                )
                            }
                        }
                    }
                }
            }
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
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                NotifyMode.entries.forEach { mode ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(mode) }
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        RadioButton(
                            selected = selected == mode,
                            onClick = { onSelect(mode) },
                        )
                        Column(modifier = Modifier.padding(top = 10.dp)) {
                            Text(mode.label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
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
