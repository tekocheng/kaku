package com.dev.bootkit.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.data.model.BootImageInspection
import com.dev.bootkit.data.model.RebootTarget
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun UpdatesSheet(
    state: BootkitUiState,
    vm: BootkitViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sem = LocalBootkitSemanticColors.current
    LaunchedEffect(state.updateChannel) {
        if (state.updateInfo == null && !state.updateChecking) vm.checkAppUpdate()
    }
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
                    "App updates",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "Installed: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = tabularStyle(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            KitSegmentedSwitch(
                items = UpdateChannel.entries,
                selectedItem = state.updateChannel,
                labelOf = { it.label },
                onSelect = vm::setUpdateChannel,
            )
            Text(
                state.updateChannel.description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )

            state.updateError?.let { err ->
                KitNoticeBanner(
                    message = err,
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                )
            }

            KitPanel(loading = state.updateChecking || state.updateDownloading) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val info = state.updateInfo
                    when {
                        info == null -> {
                            Text(
                                "Check GitHub Releases for the latest ${state.updateChannel.label.lowercase()} build.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        info.isUpdateAvailable -> {
                            val kind = if (info.isPrerelease) "CI pre-release" else "Stable"
                            val hasSha = info.expectedSha256.length == 64
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "v${info.latestVersion}",
                                    style = tabularStyle(MaterialTheme.typography.titleMedium),
                                    fontWeight = FontWeight.SemiBold,
                                )
                                KitTag(
                                    label = kind,
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                            Text(
                                "${info.apkName} · ${ReleaseParser.formatSizeCompact(info.apkSizeBytes)}",
                                style = tabularStyle(MaterialTheme.typography.bodySmall),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (!hasSha) {
                                Text(
                                    "SHA-256 checksum missing for this release; install disabled.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            KitPrimaryButton(
                                text = if (state.updateDownloading) "Downloading..." else "Install update",
                                onClick = { vm.downloadAndInstallUpdate(info) },
                                enabled = !state.updateDownloading && hasSha,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        info.isNewerTagWithoutApk -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                KitTag(
                                    label = "Pending asset",
                                    containerColor = sem.warningContainer,
                                    contentColor = sem.onWarningContainer,
                                )
                                Text(
                                    "Tag v${info.latestVersion} has no APK uploaded yet.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        else -> {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                KitTag(
                                    label = "Up to date",
                                    containerColor = sem.okContainer,
                                    contentColor = sem.onOkContainer,
                                )
                                Text(
                                    "${state.updateChannel.label} v${info.latestVersion}",
                                    style = tabularStyle(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                    if (info != null && info.releaseNotes.isNotBlank()) {
                        KitDivider(insetStart = 0.dp, insetEnd = 0.dp)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (info.publishedDate.isNotBlank()) {
                                    "What's new · ${info.publishedDate}"
                                } else {
                                    "What's new"
                                },
                                style = tabularStyle(MaterialTheme.typography.labelMedium),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = info.releaseNotes.take(2400),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                KitTonalButton(
                    text = if (state.updateChecking) "Checking..." else "Check now",
                    onClick = { vm.checkAppUpdate() },
                    enabled = !state.updateChecking,
                    modifier = Modifier.weight(1f),
                )
                KitQuietButton(
                    text = "Releases page",
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/tekocheng/bootkit/releases")),
                            )
                        }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChangelogSheet(
    state: BootkitUiState,
    vm: BootkitViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sem = LocalBootkitSemanticColors.current
    LaunchedEffect(Unit) { vm.loadAppChangelog() }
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
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        "Changelog",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "Installed: v${BuildConfig.VERSION_NAME}",
                        style = tabularStyle(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                KitQuietButton(
                    text = if (state.changelogLoading) "Loading..." else "Refresh",
                    enabled = !state.changelogLoading,
                    onClick = { vm.loadAppChangelog(force = true) },
                )
            }

            when {
                state.changelogLoading && state.changelogEntries.isEmpty() -> {
                    KitPanel(loading = true) {
                        Text(
                            "Loading Bootkit release history...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                !state.changelogError.isNullOrBlank() && state.changelogEntries.isEmpty() -> {
                    KitPanel {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                "Could not load changelog",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                state.changelogError,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            KitTonalButton(
                                text = "Retry",
                                onClick = { vm.loadAppChangelog(force = true) },
                            )
                        }
                    }
                }
                state.changelogEntries.isEmpty() -> {
                    KitPanel {
                        Text(
                            "No published Bootkit releases found yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                else -> {
                    state.changelogError?.let { err ->
                        KitNoticeBanner(
                            message = err,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    state.changelogEntries.forEach { entry ->
                        val isCurrent = entry.version.equals(BuildConfig.VERSION_NAME, ignoreCase = true)
                        KitPanel {
                            Column(
                                modifier = Modifier.padding(15.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Text(
                                            text = entry.title,
                                            style = MaterialTheme.typography.bodyLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = listOf(entry.tagName, entry.publishedDate)
                                                .filter { it.isNotBlank() }
                                                .joinToString(" · "),
                                            style = tabularStyle(MaterialTheme.typography.labelSmall),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    val (tagLabel, tagBg, tagFg) = when {
                                        isCurrent -> Triple("Current", sem.okContainer, sem.onOkContainer)
                                        entry.isPrerelease -> Triple(
                                            "CI",
                                            MaterialTheme.colorScheme.primaryContainer,
                                            MaterialTheme.colorScheme.onPrimaryContainer,
                                        )
                                        else -> Triple(
                                            "Stable",
                                            MaterialTheme.colorScheme.surfaceContainerHigh,
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    KitTag(label = tagLabel, containerColor = tagBg, contentColor = tagFg)
                                }
                                Text(
                                    text = entry.notes.take(1800).ifBlank { "No release notes provided." },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (entry.releaseUrl.startsWith("https://github.com/")) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.End,
                                    ) {
                                        KitQuietButton(
                                            text = "Open on GitHub",
                                            onClick = {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Intent.ACTION_VIEW, Uri.parse(entry.releaseUrl)),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RebootSheet(
    onDismiss: () -> Unit,
    onSelect: (RebootTarget) -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                "Reboot device",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            KitPanel {
                RebootTarget.entries.forEachIndexed { idx, target ->
                    if (idx > 0) KitDivider(insetStart = 50.dp)
                    val (subtitle, icon) = when (target) {
                        RebootTarget.SYSTEM -> "Normal system restart" to Icons.Rounded.RestartAlt
                        RebootTarget.RECOVERY -> "Boot into recovery environment" to Icons.Rounded.Build
                        RebootTarget.BOOTLOADER -> "Fastboot bootloader mode" to Icons.Rounded.DeveloperMode
                        RebootTarget.FASTBOOTD -> "Userspace fastbootd mode" to Icons.Rounded.Terminal
                    }
                    KitMenuRow(
                        title = target.label,
                        subtitle = subtitle,
                        leadingIcon = icon,
                        onClick = { onSelect(target) },
                    )
                }
            }
        }
    }
}

@Composable
internal fun ConfirmActionDialog(
    pending: PendingConfirm,
    onDismiss: () -> Unit,
    onConfirm: (secondaryOption: Boolean, useWorkflow: Boolean) -> Unit,
) {
    val blockedUntaggedDraft = pending is PendingConfirm.PromoteRelease && pending.fromDraft && pending.tagName.isBlank()
    var secondaryChecked by remember(pending) { mutableStateOf(false) }
    var useWorkflowChecked by remember(pending) {
        mutableStateOf(
            pending is PendingConfirm.PromoteRelease &&
                pending.supportsPromoteWorkflow &&
                !blockedUntaggedDraft,
        )
    }
    val (title, body, confirmLabel, destructive) = when (pending) {
        is PendingConfirm.FlashAk3 -> {
            val shaLine = when {
                pending.inspection?.shaVerified == true -> "SHA-256 verified against release notes."
                !pending.expectedSha256.isNullOrBlank() -> "SHA-256 will be verified before flashing: ${pending.expectedSha256.take(16)}..."
                pending.inspection != null -> "No release-note SHA-256 hash found. Only ZIP integrity and staging will be checked."
                else -> "Local ZIP without expected SHA-256 hash."
            }
            Quadruple(
                "Flash AnyKernel3 ZIP",
                "Package: ${pending.fileName}\n$shaLine\nStages into /data/adb/bootkit/tmp and runs update-binary in boot mode.",
                "Flash ZIP",
                false,
            )
        }
        is PendingConfirm.FlashRawImage -> {
            val target = "${pending.partition}${pending.slotSuffix}"
            val headerNote = pending.headerCheck?.summary ?: "Header will be verified under root before writing."
            Quadruple(
                "Flash $target",
                "Image: ${pending.fileName}\nTarget partition: $target\n$headerNote\nWrites with dd, zero-fills trailing space, and verifies SHA-256 read-back.",
                "Flash $target",
                true,
            )
        }
        is PendingConfirm.SwitchSlot -> Quadruple(
            "Switch active boot slot",
            "Set next boot slot to ${pending.targetSlot} using bootctl. Only proceed if ${pending.targetSlot} contains a bootable ROM and kernel.",
            "Switch to ${pending.targetSlot}",
            true,
        )
        is PendingConfirm.Reboot -> Quadruple(
            "Reboot to ${pending.target.label}",
            "The device will reboot immediately into ${pending.target.label}.",
            "Reboot",
            false,
        )
        is PendingConfirm.DeleteAsset -> Quadruple(
            "Delete release asset",
            "Permanently delete ${pending.assetName} from release ${pending.tagName} on ${pending.repo}. This cannot be undone.",
            "Delete asset",
            true,
        )
        is PendingConfirm.DeleteRelease -> {
            val tagLabel = pending.tagName.ifBlank { "draft" }
            Quadruple(
                "Delete release $tagLabel",
                "Permanently delete release $tagLabel and all of its assets from ${pending.repo}. This cannot be undone.",
                "Delete release",
                true,
            )
        }
        is PendingConfirm.PromoteRelease -> {
            val tagLabel = pending.tagName.ifBlank { "release" }
            when {
                blockedUntaggedDraft -> Quadruple(
                    "Publish draft $tagLabel",
                    "This draft release has no git tag yet. Assign a tag on GitHub before publishing.",
                    "Publish",
                    false,
                )
                useWorkflowChecked -> Quadruple(
                    if (pending.fromDraft) "Publish & send $tagLabel" else "Promote & send $tagLabel",
                    "Dispatches ${BootkitViewModel.PROMOTE_WORKFLOW_FILE} on ${pending.repo} to verify SHA-256, promote to stable, and upload to the public Telegram channel.",
                    if (pending.fromDraft) "Publish & send" else "Promote & send",
                    false,
                )
                pending.fromDraft -> Quadruple(
                    "Publish draft $tagLabel",
                    "Publish this draft release directly on ${pending.repo} (GitHub only, does not post to Telegram).",
                    "Publish",
                    false,
                )
                else -> Quadruple(
                    "Promote $tagLabel to stable",
                    "Remove the pre-release flag from $tagLabel on ${pending.repo} (GitHub only, does not post to Telegram).",
                    "Promote",
                    false,
                )
            }
        }
    }

    val showWorkflowToggle = pending is PendingConfirm.PromoteRelease &&
        pending.supportsPromoteWorkflow &&
        !blockedUntaggedDraft
    val checkboxLabel = when (pending) {
        is PendingConfirm.DeleteRelease -> pending.tagName.takeIf { it.isNotBlank() }?.let { "Also delete git tag $it" }
        is PendingConfirm.PromoteRelease -> if (pending.fromDraft && !blockedUntaggedDraft && !useWorkflowChecked) {
            "Publish as pre-release"
        } else null
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (showWorkflowToggle) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { useWorkflowChecked = !useWorkflowChecked },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = useWorkflowChecked,
                            onCheckedChange = { useWorkflowChecked = it },
                        )
                        Text(
                            text = "Use ${BootkitViewModel.PROMOTE_WORKFLOW_FILE} (post to Telegram)",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                if (checkboxLabel != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { secondaryChecked = !secondaryChecked },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = secondaryChecked,
                            onCheckedChange = { secondaryChecked = it },
                        )
                        Text(
                            text = checkboxLabel,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(
                enabled = !blockedUntaggedDraft,
                onClick = { onConfirm(secondaryChecked, useWorkflowChecked) },
                shape = RoundedCornerShape(10.dp),
                colors = if (destructive) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(confirmLabel)
            }
        },
    )
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
internal fun TaskLogDialog(
    log: TaskLogState,
    onClose: () -> Unit,
    onReboot: () -> Unit,
) {
    val sem = LocalBootkitSemanticColors.current
    val logScrollState = rememberScrollState()
    LaunchedEffect(log.lines.size) {
        if (log.lines.isNotEmpty()) logScrollState.animateScrollTo(logScrollState.maxValue)
    }
    AlertDialog(
        onDismissRequest = { if (!log.running) onClose() },
        title = { Text(log.title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (log.running) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    val ok = log.exitCode == 0
                    KitTag(
                        label = if (ok) "Finished (exit 0)" else "Failed (exit ${log.exitCode ?: -1})",
                        containerColor = if (ok) sem.okContainer else MaterialTheme.colorScheme.errorContainer,
                        contentColor = if (ok) sem.onOkContainer else MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    SelectionContainer {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 340.dp)
                                .verticalScroll(logScrollState)
                                .padding(12.dp),
                        ) {
                            Text(
                                text = if (log.lines.isEmpty()) "Waiting for output..." else log.lines.joinToString("\n"),
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            )
                        }
                    }
                }
            }
        },
        dismissButton = {
            if (!log.running && log.offerReboot) {
                TextButton(onClick = onReboot) { Text("Reboot system") }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose, enabled = !log.running) {
                Text(if (log.running) "Running..." else "Close")
            }
        },
    )
}

@Composable
internal fun BootInspectDialog(
    info: BootImageInspection,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                info.fileName.ifBlank { "Image inspection" },
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!info.ok) {
                        KitNoticeBanner(
                            message = info.error,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    } else {
                        InspectRow("Size", ReleaseParser.formatSizeCompact(info.fileSizeBytes))
                        InspectRow("Format", info.format + if (info.magic.isNotBlank()) " [${info.magic}]" else "")
                        info.headerVersion?.let { InspectRow("Header version", "v$it") }
                        info.pageSize?.let { InspectRow("Page size", "$it B") }
                        if (info.osVersion.isNotBlank()) InspectRow("OS version", info.osVersion)
                        if (info.securityPatch.isNotBlank()) InspectRow("Security patch", info.securityPatch)
                        if (info.kernelCompression.isNotBlank()) InspectRow("Kernel", info.kernelCompression)
                        if (info.kernelSize > 0L) InspectRow("Kernel size", ReleaseParser.formatSizeCompact(info.kernelSize))
                        if (info.ramdiskSize > 0L) InspectRow("Ramdisk size", ReleaseParser.formatSizeCompact(info.ramdiskSize))
                        if (info.dtbSize > 0L) InspectRow("DTB size", ReleaseParser.formatSizeCompact(info.dtbSize))
                        if (info.cmdline.isNotBlank()) InspectRow("Cmdline", info.cmdline, mono = true)
                        if (info.kernelVersionBanner.isNotBlank()) InspectRow("Banner", info.kernelVersionBanner, mono = true)
                        if (info.avbFlagsSummary.isNotBlank()) {
                            InspectRow("AVB VBMeta", info.avbFlagsSummary)
                        } else {
                            InspectRow("AVB Footer", if (info.hasAvbFooter) "Present (AVBf)" else "Absent")
                        }
                        InspectRow(
                            "Patch markers",
                            if (info.detectedPatches.isEmpty()) "None detected" else info.detectedPatches.joinToString(", "),
                        )
                        if (info.sha256.isNotBlank()) InspectRow("SHA-256", info.sha256, mono = true)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun InspectRow(label: String, value: String, mono: Boolean = false) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = if (mono) {
                MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
            } else {
                tabularStyle(MaterialTheme.typography.bodyMedium)
            },
        )
    }
}
