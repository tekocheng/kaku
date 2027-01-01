package com.dev.bootkit.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.bootkit.data.flash.FlashEngine
import com.dev.bootkit.data.model.BackupEntry
import com.dev.bootkit.data.model.DeviceInfo
import com.dev.bootkit.data.model.SlotSnapshot
import com.dev.bootkit.data.parser.ReleaseParser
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        AnimatedVisibility(
            visible = state.deviceLoading,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }

        var lastError by remember { mutableStateOf("") }
        LaunchedEffect(state.deviceError) {
            state.deviceError?.let { lastError = it }
        }
        val displayError = state.deviceError ?: lastError

        AnimatedVisibility(
            visible = !state.deviceError.isNullOrBlank(),
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut(),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        displayError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    TextButton(onClick = vm::refreshDevice) { Text("Retry") }
                }
            }
        }

        // Single tonal device header keeps slot state and kernel identity scannable without card borders.
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = dev.model,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (dev.activeSlot == "none") "Non-A/B" else "Slot ${dev.activeSlot}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Text(
                    text = listOfNotNull(
                        dev.codename,
                        "Android ${dev.androidVersion}",
                        dev.romDisplay.takeIf { it.isNotBlank() },
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (dev.unameRelease.isNotBlank()) {
                    Text(
                        text = dev.unameRelease,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = if (dev.hasRoot) {
                        listOfNotNull(dev.rootLabel, dev.selinux.takeIf { it.isNotBlank() }).joinToString(" · ")
                    } else {
                        "No root access. Releases and Actions remain available."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (dev.hasRoot && slots.isAbDevice) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf("_a", "_b").forEach { slot ->
                            val isActive = slots.activeSlot == slot
                            val isNext = slots.nextBootSlot == slot
                            val bootable = slots.statusForSlot(slot)?.bootable
                            val meta = when {
                                isActive && isNext -> "Active"
                                isNext -> "Next boot"
                                isActive -> "Current"
                                bootable == false -> "Unbootable"
                                bootable == true -> "Bootable"
                                else -> "Ready"
                            }
                            Surface(
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                shape = MaterialTheme.shapes.small,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        sheetSlot = slot
                                        showSlotsSheet = true
                                    },
                            ) {
                                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                    Text(
                                        "Slot $slot",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isActive) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = { pickAk3Launcher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                enabled = dev.hasRoot,
                modifier = Modifier.weight(1f),
            ) {
                Text("Flash AK3 ZIP")
            }
            OutlinedButton(
                onClick = { pickInspectLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.weight(1f),
            ) {
                Text("Inspect .img")
            }
        }

        SectionLabel("Tools")

        val partCount = if (slots.isAbDevice) {
            slots.partitionsForSlot(slots.activeSlot).size + slots.commonPartitions.size
        } else {
            slots.commonPartitions.size
        }

        MenuRow(
            title = "Raw partition flash",
            subtitle = if (dev.hasRoot) "Target: $rawPartTarget$targetSlot (boot, dtbo, vbmeta, ...)" else "Requires root",
            onClick = { if (dev.hasRoot) showRawSheet = true else vm.notifyUser("Partition flashing requires root.") },
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(
            title = "Backups and restore",
            subtitle = when {
                !dev.hasRoot -> "Requires root"
                state.backups.isEmpty() -> "No backups saved yet"
                else -> "${state.backups.size} saved in ${FlashEngine.sanitizeCodename(dev.codename)}-kernel-backup"
            },
            onClick = { if (dev.hasRoot) showBackupsSheet = true else vm.notifyUser("Backups require root.") },
        )
        HorizontalDivider(modifier = Modifier.padding(horizontal = 20.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MenuRow(
            title = "Partitions and slot switch",
            subtitle = when {
                !dev.hasRoot -> "Requires root"
                partCount == 0 -> "No partitions probed yet"
                else -> "$partCount partitions detected"
            },
            onClick = { if (dev.hasRoot) showSlotsSheet = true else vm.notifyUser("Slot inspection requires root.") },
        )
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
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Raw partition flash", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Partition", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlashEngine.ALLOWED_PARTITIONS.forEach { part ->
                        FilterChip(
                            selected = rawPartTarget == part,
                            onClick = { onSelectPart(part) },
                            label = { Text(part) },
                        )
                    }
                }
            }
            if (isAbDevice) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Slot", style = MaterialTheme.typography.labelLarge)
                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                        listOf("_a", "_b").forEachIndexed { idx, s ->
                            SegmentedButton(
                                selected = targetSlot == s,
                                onClick = { onSelectSlot(s) },
                                shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2),
                            ) {
                                Text("Slot $s")
                            }
                        }
                    }
                }
            }
            Button(
                onClick = onPickImage,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Pick .img for $rawPartTarget$targetSlot")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun BackupsSheet(
    codename: String,
    targetSlot: String,
    rawPartTarget: String,
    backups: List<com.dev.bootkit.data.model.BackupEntry>,
    onBackup: (List<String>) -> Unit,
    onRestore: (com.dev.bootkit.data.model.BackupEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var mode by remember { mutableStateOf(0) }
    val backupSelection = remember { mutableStateListOf("boot", "dtbo", "vbmeta") }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Backups and restore", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Saved (${backups.size})", "New backup").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = mode == idx,
                        onClick = { mode = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2),
                    ) {
                        Text(label)
                    }
                }
            }

            if (mode == 0) {
                if (backups.isEmpty()) {
                    Text(
                        "No backups found yet. Switch to New backup to save boot and dtbo first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
                    backups.forEachIndexed { idx, entry ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    entry.name,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "${ReleaseParser.formatSizeCompact(entry.sizeBytes)} · ${fmt.format(Date(entry.lastModifiedMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { onRestore(entry) }) {
                                Text("Restore")
                            }
                        }
                    }
                }
            } else {
                Text(
                    "Saves to /sdcard/${FlashEngine.sanitizeCodename(codename)}-kernel-backup/" +
                        if (targetSlot.isNotBlank()) " (slot $targetSlot)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlashEngine.ALLOWED_PARTITIONS.forEach { part ->
                        val selected = part in backupSelection
                        FilterChip(
                            selected = selected,
                            onClick = { if (selected) backupSelection.remove(part) else backupSelection.add(part) },
                            label = { Text(part) },
                        )
                    }
                }
                Button(
                    onClick = { onBackup(backupSelection.toList()) },
                    enabled = backupSelection.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Back up selected (${backupSelection.size})")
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotDetailSheet(
    slots: com.dev.bootkit.data.model.SlotSnapshot,
    selectedSlot: String,
    onSelectSlot: (String) -> Unit,
    onSwitchSlot: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Partitions and slots", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (slots.isAbDevice) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    listOf("_a", "_b").forEachIndexed { idx, s ->
                        SegmentedButton(
                            selected = selectedSlot == s,
                            onClick = { onSelectSlot(s) },
                            shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2),
                        ) {
                            Text("Slot $s")
                        }
                    }
                }
                val status = slots.statusForSlot(selectedSlot)
                val flags = buildList {
                    if (slots.activeSlot == selectedSlot) add("Active")
                    if (slots.nextBootSlot == selectedSlot) add("Next boot")
                    when (status?.bootable) {
                        true -> add("Bootable")
                        false -> add("Unbootable")
                        null -> {}
                    }
                    if (status?.successful == true) add("Successful")
                }.joinToString(" · ")
                if (flags.isNotBlank()) {
                    Text(flags, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val parts = slots.partitionsForSlot(selectedSlot)
                if (parts.isEmpty()) {
                    Text("No slotted partitions detected on $selectedSlot.", style = MaterialTheme.typography.bodySmall)
                } else {
                    parts.forEachIndexed { idx, p ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text("${p.name}$selectedSlot", style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                            Text(ReleaseParser.formatSizeCompact(p.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val canSwitch = slots.bootctlAvailable &&
                    slots.nextBootSlot != selectedSlot &&
                    status?.bootable != false
                if (canSwitch) {
                    Button(
                        onClick = { onSwitchSlot(selectedSlot) },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Set slot $selectedSlot active")
                    }
                }
            }
            if (slots.commonPartitions.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Unslotted partitions", style = MaterialTheme.typography.labelLarge)
                slots.commonPartitions.forEach { p ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(p.name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                        Text(ReleaseParser.formatSizeCompact(p.sizeBytes), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
