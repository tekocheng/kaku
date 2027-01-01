package com.dev.kaku.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.kaku.BuildConfig
import com.dev.kaku.R
import com.dev.kaku.data.model.BootImageInspection
import com.dev.kaku.data.model.RebootTarget
import com.dev.kaku.data.model.UpdateChannel
import com.dev.kaku.data.parser.ReleaseParser

private val TAB_LABELS = listOf("Flash", "Releases", "Actions", "Settings")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KakuRoot(
    state: KakuUiState,
    vm: KakuViewModel,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showUpdatesSheet by remember { mutableStateOf(false) }
    var showRebootSheet by remember { mutableStateOf(false) }

    LaunchedEffect(state.noticeMessage) {
        val msg = state.noticeMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        vm.clearNotice()
    }

    val hasActiveRun = state.runs.any {
        it.status == "queued" || it.status == "in_progress" || it.status == "waiting"
    }
    val latestRunFailed = !hasActiveRun && state.runs.firstOrNull()?.let {
        it.conclusion == "failure" || it.conclusion == "timed_out"
    } == true
    val hasAppUpdate = state.updateInfo?.isUpdateAvailable == true

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .safeDrawingPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    KakuMonogram()
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Kaku",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        val subtitle = when (state.selectedTab) {
                            0 -> if (state.device.codename != "unknown") {
                                "${state.device.codename} · ${if (state.device.hasRoot) state.device.rootLabel else "No root"}"
                            } else "Kernel flasher"
                            1, 2 -> state.repo
                            else -> "v${BuildConfig.VERSION_NAME}"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { showUpdatesSheet = true }) {
                        BadgedBox(
                            badge = {
                                if (hasAppUpdate) {
                                    Badge(containerColor = MaterialTheme.colorScheme.primary)
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = if (hasAppUpdate) "App updates, update available" else "App updates",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.device.hasRoot) {
                        IconButton(onClick = { showRebootSheet = true }) {
                            Icon(
                                imageVector = Icons.Rounded.PowerSettingsNew,
                                contentDescription = "Reboot options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (state.selectedTab != 3) {
                        IconButton(
                            onClick = {
                                when (state.selectedTab) {
                                    0 -> vm.refreshDevice()
                                    1 -> vm.refreshReleases()
                                    2 -> vm.refreshActions()
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh current view",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            PrimaryTabRow(
                selectedTabIndex = state.selectedTab,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                TAB_LABELS.forEachIndexed { idx, label ->
                    val dotColor = if (idx == 2) {
                        when {
                            hasActiveRun -> MaterialTheme.colorScheme.primary
                            latestRunFailed -> MaterialTheme.colorScheme.error
                            else -> null
                        }
                    } else null
                    val tabA11y = when {
                        idx == 2 && hasActiveRun -> "$label, active run"
                        idx == 2 && latestRunFailed -> "$label, latest run failed"
                        else -> label
                    }
                    Tab(
                        selected = state.selectedTab == idx,
                        onClick = { vm.selectTab(idx) },
                        modifier = Modifier.semantics { contentDescription = tabA11y },
                        text = {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = label,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontWeight = if (state.selectedTab == idx) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                if (dotColor != null) {
                                    Badge(
                                        modifier = Modifier.size(7.dp),
                                        containerColor = dotColor,
                                    )
                                }
                            }
                        },
                    )
                }
            }

            when (state.selectedTab) {
                0 -> SlotsTab(state = state, vm = vm)
                1 -> ReleasesTab(state = state, vm = vm)
                2 -> ActionsTab(state = state, vm = vm)
                3 -> SettingsTab(
                    state = state,
                    vm = vm,
                    onOpenUpdates = { showUpdatesSheet = true },
                )
            }
        }
    }

    if (showUpdatesSheet) {
        UpdatesSheet(
            state = state,
            vm = vm,
            onDismiss = { showUpdatesSheet = false },
        )
    }

    if (showRebootSheet) {
        RebootSheet(
            onDismiss = { showRebootSheet = false },
            onSelect = { target ->
                showRebootSheet = false
                vm.requestReboot(target)
            },
        )
    }

    state.pendingConfirm?.let { confirm ->
        ConfirmActionDialog(
            pending = confirm,
            onDismiss = vm::dismissConfirm,
            onConfirm = { deleteTag -> vm.confirmPendingAction(deleteTag) },
        )
    }

    state.taskLog?.let { log ->
        TaskLogDialog(
            log = log,
            onClose = vm::dismissTaskLog,
            onReboot = {
                vm.dismissTaskLog()
                vm.requestReboot(RebootTarget.SYSTEM)
            },
        )
    }

    state.inspectionDialog?.let { info ->
        BootInspectDialog(info = info, onDismiss = vm::dismissInspection)
    }

    state.dispatchDialogWorkflow?.let { wf ->
        WorkflowDispatchDialog(
            workflow = wf,
            isLoadingSchema = state.dispatchSchemaLoading,
            schemaError = state.dispatchSchemaError,
            onDismiss = vm::dismissDispatchDialog,
            onDispatch = { inputs -> vm.dispatchWorkflow(wf, inputs) },
        )
    }
}

@Composable
internal fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
    )
}

@Composable
internal fun MenuRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun UpdatesSheet(
    state: KakuUiState,
    vm: KakuViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column {
                Text("App updates", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    "Installed: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Release channel", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    UpdateChannel.entries.forEach { ch ->
                        FilterChip(
                            selected = state.updateChannel == ch,
                            onClick = { vm.setUpdateChannel(ch) },
                            label = { Text(ch.label) },
                        )
                    }
                }
                Text(
                    state.updateChannel.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (state.updateChecking || state.updateDownloading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            state.updateError?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }
            state.updateInfo?.let { info ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                when {
                    info.isUpdateAvailable -> {
                        val kind = if (info.isPrerelease) "CI pre-release" else "Stable"
                        val hasSha = info.expectedSha256.length == 64
                        Text(
                            "v${info.latestVersion} ($kind, ${ReleaseParser.formatSizeCompact(info.apkSizeBytes)})",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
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
                            modifier = Modifier.fillMaxWidth(),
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
                            "Up to date on ${state.updateChannel.label} (v${info.latestVersion}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { vm.checkAppUpdate() },
                    enabled = !state.updateChecking,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (state.updateChecking) "Checking..." else "Check now")
                }
                TextButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/tekocheng/kaku/releases")),
                            )
                        }
                    },
                ) {
                    Text("Releases page")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun RebootSheet(
    onDismiss: () -> Unit,
    onSelect: (RebootTarget) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
            Text(
                "Reboot device",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            RebootTarget.entries.forEachIndexed { idx, target ->
                if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                MenuRow(
                    title = target.label,
                    subtitle = when (target) {
                        RebootTarget.SYSTEM -> "Normal reboot"
                        RebootTarget.RECOVERY -> "Boot into recovery mode"
                        RebootTarget.BOOTLOADER -> "Fastboot bootloader mode"
                        RebootTarget.FASTBOOTD -> "Userspace fastbootd"
                    },
                    onClick = { onSelect(target) },
                )
            }
        }
    }
}

@Composable
private fun KakuMonogram() {
    val arcColor = MaterialTheme.colorScheme.primary
    val kanjiColor = MaterialTheme.colorScheme.onBackground
    val sealColor = Color(0xFFD14B3A)
    Box(
        modifier = Modifier.size(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val stroke = w * 0.08f
            val r = (w - stroke * 2f) / 2f
            drawArc(
                color = arcColor,
                startAngle = 25f,
                sweepAngle = 291f,
                useCenter = false,
                topLeft = Offset(stroke, stroke),
                size = Size(w - stroke * 2f, w - stroke * 2f),
                style = Stroke(width = stroke, cap = StrokeCap.Round),
            )
            drawCircle(
                color = sealColor,
                radius = w * 0.075f,
                center = Offset(w / 2f + r * 0.754f, w / 2f - r * 0.421f),
            )
        }
        Icon(
            painter = painterResource(R.drawable.ic_kaku_kanji),
            contentDescription = null,
            tint = kanjiColor,
            modifier = Modifier.size(26.dp),
        )
    }
}

@Composable
private fun ConfirmActionDialog(
    pending: PendingConfirm,
    onDismiss: () -> Unit,
    onConfirm: (deleteGitTag: Boolean) -> Unit,
) {
    var deleteTagChecked by remember(pending) { mutableStateOf(false) }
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
                "Package: ${pending.fileName}\n$shaLine\nStages into /data/adb/kaku/tmp and runs update-binary in boot mode.",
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
        is PendingConfirm.DeleteRelease -> Quadruple(
            "Delete release ${pending.tagName}",
            "Permanently delete release ${pending.tagName} and all of its assets from ${pending.repo}. This cannot be undone.",
            "Delete release",
            true,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (pending is PendingConfirm.DeleteRelease) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = deleteTagChecked,
                            onCheckedChange = { deleteTagChecked = it },
                        )
                        Text(
                            text = "Also delete git tag ${pending.tagName}",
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
                onClick = { onConfirm(deleteTagChecked) },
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
private fun TaskLogDialog(
    log: TaskLogState,
    onClose: () -> Unit,
    onReboot: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!log.running) onClose() },
        title = { Text(log.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (log.running) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                } else {
                    val status = if (log.exitCode == 0) "Finished (exit 0)" else "Failed (exit ${log.exitCode ?: -1})"
                    Text(
                        text = status,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (log.exitCode == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
                SelectionContainer {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 360.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        Text(
                            text = if (log.lines.isEmpty()) "Waiting for output..." else log.lines.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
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
private fun BootInspectDialog(
    info: BootImageInspection,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(info.fileName.ifBlank { "Image inspection" }) },
        text = {
            SelectionContainer {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!info.ok) {
                        Text(info.error, color = MaterialTheme.colorScheme.error)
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
    Column(modifier = Modifier.fillMaxWidth()) {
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
                MaterialTheme.typography.bodyMedium
            },
        )
    }
}
