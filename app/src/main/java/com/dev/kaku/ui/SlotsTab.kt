package com.dev.kaku.ui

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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dev.kaku.data.flash.FlashEngine
import com.dev.kaku.data.model.RebootTarget
import com.dev.kaku.data.model.SlotBootStatus
import com.dev.kaku.data.model.SlotPartitionInfo
import com.dev.kaku.data.parser.ReleaseParser
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SlotsTab(
    state: KakuUiState,
    vm: KakuViewModel,
) {
    val dev = state.device
    val slots = state.slots
    var targetSlot by remember(slots.activeSlot) {
        mutableStateOf(if (slots.activeSlot == "_a" || slots.activeSlot == "_b") slots.activeSlot else "")
    }
    var rawPartTarget by remember { mutableStateOf("boot") }
    val backupSelection = remember { mutableStateListOf("boot", "dtbo", "vbmeta") }

    val pickAk3Launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.stagePickedZipForFlash(uri)
    }
    val pickInspectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.stagePickedImageForInspect(uri)
    }
    val pickRawImgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.preparePickedImageForFlash(uri, targetSlot, rawPartTarget)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (state.deviceLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                "Reading device slots, partitions, and root state...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.deviceError?.let { err ->
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Device check failed", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                    Text(err, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = vm::refreshDevice) { Text("Retry check") }
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(dev.model, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    listOf(
                        dev.codename,
                        "Android ${dev.androidVersion}",
                        dev.romDisplay.takeIf { it.isNotBlank() },
                    ).filterNotNull().joinToString(" | "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (dev.unameRelease.isNotBlank()) {
                    Text(
                        dev.unameRelease,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Active slot: ${if (dev.activeSlot == "none") "Non-A/B" else dev.activeSlot}", style = MaterialTheme.typography.bodySmall)
                    Text("Root: ${dev.rootLabel}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                }
                if (dev.selinux.isNotBlank()) {
                    Text("SELinux: ${dev.selinux}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (!dev.hasRoot) {
                    Text(
                        "Partition flashing, backups, and slot switching require root. Releases and Actions remain available.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        OutlinedCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Flash and inspect", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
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

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text(
                    "Raw partition image flash",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FlashEngine.ALLOWED_PARTITIONS.forEach { part ->
                        FilterChip(
                            selected = rawPartTarget == part,
                            onClick = { rawPartTarget = part },
                            label = { Text(part) },
                        )
                    }
                }
                if (slots.isAbDevice) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("_a", "_b").forEach { s ->
                            FilterChip(
                                selected = targetSlot == s,
                                onClick = { targetSlot = s },
                                label = { Text("Slot $s") },
                            )
                        }
                    }
                }
                OutlinedButton(
                    onClick = { pickRawImgLauncher.launch(arrayOf("*/*")) },
                    enabled = dev.hasRoot,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Pick .img for $rawPartTarget$targetSlot")
                }
            }
        }

        if (dev.hasRoot && slots.isAbDevice) {
            listOf("_a", "_b").forEach { slot ->
                SlotCard(
                    slot = slot,
                    isActive = slots.activeSlot == slot,
                    isNextBoot = slots.nextBootSlot == slot,
                    status = slots.statusForSlot(slot),
                    partitions = slots.partitionsForSlot(slot),
                    canSwitch = slots.bootctlAvailable && slots.nextBootSlot != slot && slots.statusForSlot(slot)?.bootable != false,
                    onSwitch = { vm.requestSlotSwitch(slot) },
                )
            }
        }

        if (dev.hasRoot && slots.commonPartitions.isNotEmpty()) {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Unslotted partitions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    slots.commonPartitions.forEach { p ->
                        Text(
                            "${p.name}: ${ReleaseParser.formatSizeCompact(p.sizeBytes)}",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }
            }
        }

        if (dev.hasRoot) {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Backup partitions", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Saves .img files to /sdcard/${FlashEngine.sanitizeCodename(dev.codename)}-kernel-backup/",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FlashEngine.ALLOWED_PARTITIONS.forEach { part ->
                            val selected = part in backupSelection
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    if (selected) backupSelection.remove(part) else backupSelection.add(part)
                                },
                                label = { Text(part) },
                            )
                        }
                    }
                    Button(
                        onClick = { vm.executeBackup(targetSlot, backupSelection.toList()) },
                        enabled = backupSelection.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Back up selected (${backupSelection.size})")
                    }
                }
            }

            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Saved backups", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (state.backups.isEmpty()) {
                        Text(
                            "No backups found yet. Back up boot and dtbo before flashing a new kernel.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }
                        state.backups.forEachIndexed { idx, entry ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        entry.name,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    )
                                    Text(
                                        "${ReleaseParser.formatSizeCompact(entry.sizeBytes)} | ${fmt.format(Date(entry.lastModifiedMs))}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                TextButton(
                                    onClick = { vm.requestBackupRestore(entry, targetSlot, rawPartTarget) },
                                ) {
                                    Text("Restore")
                                }
                            }
                        }
                    }
                }
            }

            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Reboot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        RebootTarget.entries.forEach { target ->
                            OutlinedButton(onClick = { vm.requestReboot(target) }) {
                                Text(target.label)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SlotCard(
    slot: String,
    isActive: Boolean,
    isNextBoot: Boolean,
    status: SlotBootStatus?,
    partitions: List<SlotPartitionInfo>,
    canSwitch: Boolean,
    onSwitch: () -> Unit,
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val flags = buildList {
                    if (isActive) add("Active")
                    if (isNextBoot && !isActive) add("Next boot")
                    when (status?.bootable) {
                        true -> add("Bootable")
                        false -> add("Unbootable")
                        null -> {}
                    }
                    if (status?.successful == true) add("Successful")
                }.joinToString(" | ")
                Column {
                    Text("Slot $slot", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    if (flags.isNotBlank()) {
                        Text(flags, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (canSwitch) {
                    OutlinedButton(onClick = onSwitch) { Text("Set active") }
                }
            }
            if (partitions.isEmpty()) {
                Text(
                    "No matching partitions detected on this slot.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                partitions.forEach { p ->
                    Text(
                        "${p.name}$slot: ${ReleaseParser.formatSizeCompact(p.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        }
    }
}
