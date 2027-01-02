package com.dev.bootkit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.bootkit.data.flash.FlashEngine
import com.dev.bootkit.data.model.BackupEntry
import com.dev.bootkit.data.model.DeviceInfo
import com.dev.bootkit.data.model.SlotSnapshot
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SlotsTabState(
    val device: DeviceInfo,
    val slots: SlotSnapshot,
    val backups: List<BackupEntry>,
    val deviceLoading: Boolean,
    val deviceError: String?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlotsTab(
    state: SlotsTabState,
    vm: BootkitViewModel,
) {
    val sem = LocalBootkitSemanticColors.current
    val bottomClearance = LocalBottomBarPadding.current
    val dev = state.device
    val slots = state.slots
    var targetSlot by remember(slots.activeSlot) {
        mutableStateOf(if (slots.activeSlot == "_a" || slots.activeSlot == "_b") slots.activeSlot else "")
    }
    var rawPartTarget by remember { mutableStateOf("boot") }
    var showRawSheet by remember { mutableStateOf(false) }
    var showBackupsSheet by remember { mutableStateOf(false) }
    var showSlotsSheet by remember { mutableStateOf(false) }
    var sheetSlot by remember(slots.activeSlot) {
        mutableStateOf(if (slots.activeSlot == "_b") "_b" else "_a")
    }

    val pickAk3Launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.stagePickedZipForFlash(uri)
    }
    val pickInspectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.stagePickedImageForInspect(uri)
    }
    val pickRawImgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            showRawSheet = false
            vm.preparePickedImageForFlash(uri, targetSlot, rawPartTarget)
        }
    }

    var lastError by remember { mutableStateOf("") }
    LaunchedEffect(state.deviceError) {
        state.deviceError?.let { lastError = it }
    }
    val displayError = state.deviceError ?: lastError

    val partCount = if (slots.isAbDevice) {
        slots.partitionsForSlot(slots.activeSlot).size + slots.commonPartitions.size
    } else {
        slots.commonPartitions.size
    }

    PullToRefreshBox(
        isRefreshing = state.deviceLoading,
        onRefresh = vm::refreshDevice,
        modifier = Modifier.fillMaxSize(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
        AnimatedVisibility(
            visible = !state.deviceError.isNullOrBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            KitNoticeBanner(
                message = displayError,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                actionLabel = "Retry",
                onAction = vm::refreshDevice,
            )
        }

        // Single focal workbench panel: slot readout, kernel identity, root posture, and A/B quick tiles.
        KitPanel {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = if (dev.activeSlot == "none") "Non-A/B" else "Slot ${dev.activeSlot}",
                            style = tabularStyle(MaterialTheme.typography.headlineMedium.copy(fontSize = 26.sp)),
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = listOfNotNull(
                                dev.model,
                                dev.codename.takeIf { it != "unknown" },
                                "Android ${dev.androidVersion}".takeIf { dev.androidVersion != "unknown" },
                            ).joinToString(" · "),
                            style = tabularStyle(MaterialTheme.typography.bodySmall),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    KitTag(
                        label = if (dev.hasRoot) dev.rootLabel else "No root",
                        containerColor = if (dev.hasRoot) sem.okContainer else sem.warningContainer,
                        contentColor = if (dev.hasRoot) sem.onOkContainer else sem.onWarningContainer,
                        dotColor = if (dev.hasRoot) sem.ok else sem.warning,
                    )
                }

                if (dev.unameRelease.isNotBlank() || dev.romDisplay.isNotBlank() || dev.selinux.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (dev.unameRelease.isNotBlank()) {
                            Text(
                                text = dev.unameRelease,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        val envMeta = listOfNotNull(
                            dev.romDisplay.takeIf { it.isNotBlank() },
                            dev.selinux.takeIf { it.isNotBlank() }?.let { "SELinux: $it" },
                        ).joinToString(" · ")
                        if (envMeta.isNotBlank()) {
                            Text(
                                text = envMeta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (!dev.hasRoot) {
                    Text(
                        text = "Root access is required for flashing and backups. Releases and Actions remain available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else if (slots.isAbDevice) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("_a", "_b").forEach { slot ->
                            val isActive = slots.activeSlot == slot
                            val isNext = slots.nextBootSlot == slot
                            val bootable = slots.statusForSlot(slot)?.bootable
                            val meta = when {
                                isActive && isNext -> "Active · Next"
                                isNext -> "Next boot"
                                isActive -> "Current"
                                bootable == false -> "Unbootable"
                                bootable == true -> "Bootable"
                                else -> "Standby"
                            }
                            Surface(
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = if (isActive) {
                                    BorderStroke(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                                } else null,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .defaultMinSize(minHeight = 52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button) {
                                        sheetSlot = slot
                                        showSlotsSheet = true
                                    },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "Slot $slot",
                                        style = tabularStyle(MaterialTheme.typography.labelLarge),
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        },
                                    )
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when {
                                            bootable == false -> MaterialTheme.colorScheme.error
                                            isActive -> MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Primary workbench actions directly beneath the focal readout.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            KitPrimaryButton(
                text = "Flash AK3 ZIP",
                icon = Icons.Rounded.SystemUpdateAlt,
                enabled = dev.hasRoot,
                onClick = { pickAk3Launcher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                modifier = Modifier.weight(1f),
            )
            KitTonalButton(
                text = "Inspect .img",
                icon = Icons.Rounded.FindInPage,
                onClick = { pickInspectLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f),
            )
        }

        Column {
            KitSectionLabel(text = "Partition & backup tools")
            KitPanel {
                KitMenuRow(
                    title = "Raw partition flash",
                    subtitle = if (dev.hasRoot) "Target: $rawPartTarget$targetSlot" else "Requires root",
                    leadingIcon = Icons.Rounded.Storage,
                    onClick = { if (dev.hasRoot) showRawSheet = true else vm.notifyUser("Partition flashing requires root.") },
                )
                KitDivider(insetStart = 50.dp)
                KitMenuRow(
                    title = "Backups and restore",
                    subtitle = when {
                        !dev.hasRoot -> "Requires root"
                        state.backups.isEmpty() -> "No backups saved yet"
                        else -> "${state.backups.size} saved in ${FlashEngine.sanitizeCodename(dev.codename)}-kernel-backup"
                    },
                    leadingIcon = Icons.Rounded.History,
                    onClick = { if (dev.hasRoot) showBackupsSheet = true else vm.notifyUser("Backups require root.") },
                )
                KitDivider(insetStart = 50.dp)
                KitMenuRow(
                    title = "Partitions and slot switch",
                    subtitle = when {
                        !dev.hasRoot -> "Requires root"
                        partCount == 0 -> "No partitions probed yet"
                        else -> "$partCount partitions detected"
                    },
                    leadingIcon = Icons.Rounded.SwapHoriz,
                    onClick = { if (dev.hasRoot) showSlotsSheet = true else vm.notifyUser("Slot inspection requires root.") },
                )
            }
        }

        Spacer(Modifier.height(bottomClearance))
        }
    }

    if (showRawSheet) {
        RawFlashSheet(
            isAbDevice = slots.isAbDevice,
            rawPartTarget = rawPartTarget,
            targetSlot = targetSlot,
            onSelectPart = { rawPartTarget = it },
            onSelectSlot = { targetSlot = it },
            onPickImage = { pickRawImgLauncher.launch(arrayOf("*/*")) },
            onDismiss = { showRawSheet = false },
        )
    }

    if (showBackupsSheet) {
        BackupsSheet(
            codename = dev.codename,
            targetSlot = targetSlot,
            rawPartTarget = rawPartTarget,
            backups = state.backups,
            onBackup = { parts ->
                showBackupsSheet = false
                vm.executeBackup(targetSlot, parts)
            },
            onRestore = { entry ->
                showBackupsSheet = false
                vm.requestBackupRestore(entry, targetSlot, rawPartTarget)
            },
            onDismiss = { showBackupsSheet = false },
        )
    }

    if (showSlotsSheet) {
        SlotDetailSheet(
            slots = slots,
            selectedSlot = sheetSlot,
            onSelectSlot = { sheetSlot = it },
            onSwitchSlot = { slot ->
                showSlotsSheet = false
                vm.requestSlotSwitch(slot)
            },
            onDismiss = { showSlotsSheet = false },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RawFlashSheet(
    isAbDevice: Boolean,
    rawPartTarget: String,
    targetSlot: String,
    onSelectPart: (String) -> Unit,
    onSelectSlot: (String) -> Unit,
    onPickImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                "Raw partition flash",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            KitPanel {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Partition", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FlashEngine.ALLOWED_PARTITIONS.forEach { part ->
                            FilterChip(
                                selected = rawPartTarget == part,
                                onClick = { onSelectPart(part) },
                                shape = RoundedCornerShape(10.dp),
                                label = { Text(part, style = MaterialTheme.typography.labelMedium) },
                            )
                        }
                    }
                }
            }
            if (isAbDevice) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Target slot",
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    KitSegmentedSwitch(
                        items = listOf("_a", "_b"),
                        selectedItem = targetSlot.ifBlank { "_a" },
                        labelOf = { "Slot $it" },
                        onSelect = onSelectSlot,
                    )
                }
            }
            KitPrimaryButton(
                text = "Pick .img for $rawPartTarget$targetSlot",
                onClick = onPickImage,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BackupsSheet(
    codename: String,
    targetSlot: String,
    rawPartTarget: String,
    backups: List<BackupEntry>,
    onBackup: (List<String>) -> Unit,
    onRestore: (BackupEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by remember { mutableStateOf(0) }
    val backupSelection = remember { mutableStateListOf("boot", "dtbo", "vbmeta") }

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
            Text(
                "Backups and restore",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            KitSegmentedSwitch(
                items = listOf(0, 1),
                selectedItem = mode,
                labelOf = { if (it == 0) "Saved (${backups.size})" else "New backup" },
                onSelect = { mode = it },
            )

            if (mode == 0) {
                KitPanel {
                    if (backups.isEmpty()) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text("No backups saved yet", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                "Switch to New backup to dump boot, dtbo, and vbmeta before flashing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
                        backups.forEachIndexed { idx, entry ->
                            if (idx > 0) KitDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        entry.name,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${ReleaseParser.formatSizeCompact(entry.sizeBytes)} · ${fmt.format(Date(entry.lastModifiedMs))}",
                                        style = tabularStyle(MaterialTheme.typography.labelSmall),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                KitQuietButton(
                                    text = "Restore",
                                    onClick = { onRestore(entry) },
                                )
                            }
                        }
                    }
                }
            } else {
                KitPanel {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            "/sdcard/${FlashEngine.sanitizeCodename(codename)}-kernel-backup/" +
                                if (targetSlot.isNotBlank()) " (slot $targetSlot)" else "",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            FlashEngine.ALLOWED_PARTITIONS.forEach { part ->
                                val selected = part in backupSelection
                                FilterChip(
                                    selected = selected,
                                    onClick = { if (selected) backupSelection.remove(part) else backupSelection.add(part) },
                                    shape = RoundedCornerShape(10.dp),
                                    label = { Text(part, style = MaterialTheme.typography.labelMedium) },
                                )
                            }
                        }
                        if (rawPartTarget.isNotBlank() && backups.any { it.guessedPartition.isBlank() && !it.isZip }) {
                            Text(
                                "Manual restore fallback partition: $rawPartTarget",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                KitPrimaryButton(
                    text = "Back up selected (${backupSelection.size})",
                    onClick = { onBackup(backupSelection.toList()) },
                    enabled = backupSelection.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SlotDetailSheet(
    slots: SlotSnapshot,
    selectedSlot: String,
    onSelectSlot: (String) -> Unit,
    onSwitchSlot: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sem = LocalBootkitSemanticColors.current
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
            Text(
                "Partitions and slots",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            if (slots.isAbDevice) {
                KitSegmentedSwitch(
                    items = listOf("_a", "_b"),
                    selectedItem = selectedSlot,
                    labelOf = { "Slot $it" },
                    onSelect = onSelectSlot,
                )
                val status = slots.statusForSlot(selectedSlot)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (slots.activeSlot == selectedSlot) {
                        KitTag("Active", MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                    if (slots.nextBootSlot == selectedSlot) {
                        KitTag("Next boot", MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
                    }
                    when (status?.bootable) {
                        true -> KitTag("Bootable", sem.okContainer, sem.onOkContainer)
                        false -> KitTag("Unbootable", MaterialTheme.colorScheme.errorContainer, MaterialTheme.colorScheme.onErrorContainer)
                        null -> {}
                    }
                    if (status?.successful == true) {
                        KitTag("Successful", sem.okContainer, sem.onOkContainer)
                    }
                }
                val parts = slots.partitionsForSlot(selectedSlot)
                KitPanel {
                    if (parts.isEmpty()) {
                        Text(
                            "No slotted partitions detected on $selectedSlot.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    } else {
                        parts.forEachIndexed { idx, p ->
                            if (idx > 0) KitDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 11.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${p.name}$selectedSlot",
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                Text(
                                    ReleaseParser.formatSizeCompact(p.sizeBytes),
                                    style = tabularStyle(MaterialTheme.typography.bodySmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                val canSwitch = slots.bootctlAvailable &&
                    slots.nextBootSlot != selectedSlot &&
                    status?.bootable != false
                if (canSwitch) {
                    KitPrimaryButton(
                        text = "Set slot $selectedSlot active",
                        onClick = { onSwitchSlot(selectedSlot) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (slots.commonPartitions.isNotEmpty()) {
                KitSectionLabel(text = "Unslotted partitions")
                KitPanel {
                    slots.commonPartitions.forEachIndexed { idx, p ->
                        if (idx > 0) KitDivider()
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                p.name,
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            Text(
                                ReleaseParser.formatSizeCompact(p.sizeBytes),
                                style = tabularStyle(MaterialTheme.typography.bodySmall),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
