package com.dev.kaku.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dev.kaku.data.model.ReleaseViewItem
import com.dev.kaku.data.parser.ReleaseParser

@Composable
fun ReleasesTab(
    state: KakuUiState,
    vm: KakuViewModel,
) {
    val clipboard = LocalClipboardManager.current
    val availableSources = remember(state.releases) {
        val present = state.releases.map { it.sourceLabel }.toSet()
        listOf("All") + ReleaseParser.SOURCE_LABELS.drop(1).filter { it in present }
    }
    val filtered = remember(state.releases, state.releaseSearch, state.releaseSourceFilter) {
        val q = state.releaseSearch.trim().lowercase()
        state.releases.filter { item ->
            val srcOk = state.releaseSourceFilter == "All" || item.sourceLabel == state.releaseSourceFilter
            val qOk = q.isEmpty() ||
                item.release.tagName.lowercase().contains(q) ||
                item.release.name.orEmpty().lowercase().contains(q) ||
                item.uname.lowercase().contains(q) ||
                item.managerLabel.lowercase().contains(q) ||
                item.release.assets.any { it.name.lowercase().contains(q) }
            srcOk && qOk
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Column(
                modifier = Modifier.padding(top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = state.releaseSearch,
                    onValueChange = vm::setReleaseSearch,
                    label = { Text("Search releases") },
                    placeholder = { Text("Tag, ROM, uname, manager, or asset") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (state.device.detectedRomSource.isNotBlank()) {
                    val hasMatch = state.releases.any { it.sourceLabel == state.device.detectedRomSource }
                    val note = when {
                        state.releases.isEmpty() -> "Detected ROM: ${state.device.detectedRomSource}"
                        hasMatch && state.releaseSourceFilter == state.device.detectedRomSource ->
                            "Auto-filtered to detected ROM: ${state.device.detectedRomSource}"
                        hasMatch -> "Detected ROM: ${state.device.detectedRomSource}"
                        else -> "Detected ROM: ${state.device.detectedRomSource} (no matching releases)"
                    }
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    availableSources.forEach { src ->
                        FilterChip(
                            selected = state.releaseSourceFilter == src,
                            onClick = { vm.setReleaseSourceFilter(src) },
                            label = { Text(src) },
                        )
                    }
                }
                state.activeDownloadName?.let { dlName ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Downloading $dlName", style = MaterialTheme.typography.bodySmall)
                        if (state.downloadProgress > 0f) {
                            LinearProgressIndicator(
                                progress = { state.downloadProgress },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        if (state.releasesLoading) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "Loading releases from ${state.repo}...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else if (!state.releasesError.isNullOrBlank()) {
            item {
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Could not load releases", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        Text(state.releasesError, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = vm::refreshReleases) { Text("Retry") }
                    }
                }
            }
        } else if (filtered.isEmpty()) {
            item {
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            if (state.releases.isEmpty()) "No published releases found" else "No matching releases",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            if (state.releases.isEmpty()) {
                                "Check the target repository in Settings or publish a release."
                            } else {
                                "Clear the search query or switch the ROM filter to All."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.release.id }) { item ->
                ReleaseCard(
                    item = item,
                    hasRoot = state.device.hasRoot,
                    hasPat = state.hasPat,
                    downloading = state.activeDownloadName != null,
                    onDownload = { asset, sha, flash -> vm.downloadReleaseAsset(asset, sha, flash) },
                    onCopySha = { sha ->
                        clipboard.setText(AnnotatedString(sha))
                        vm.notifyUser("SHA-256 copied.")
                    },
                    onDeleteAsset = { asset -> vm.requestDeleteAsset(item.release.tagName, asset) },
                    onDeleteRelease = { vm.requestDeleteRelease(item) },
                )
            }
        }

        item { androidx.compose.foundation.layout.Spacer(Modifier.padding(bottom = 12.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseCard(
    item: ReleaseViewItem,
    hasRoot: Boolean,
    hasPat: Boolean,
    downloading: Boolean,
    onDownload: (com.dev.kaku.data.model.ReleaseAsset, String, Boolean) -> Unit,
    onCopySha: (String) -> Unit,
    onDeleteAsset: (com.dev.kaku.data.model.ReleaseAsset) -> Unit,
    onDeleteRelease: () -> Unit,
) {
    var notesExpanded by remember(item.release.id) { mutableStateOf(false) }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = item.release.name?.ifBlank { item.release.tagName } ?: item.release.tagName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = "${item.release.tagName} | ${item.publishedDate} | ${item.badges.joinToString(", ")}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (item.uname.isNotBlank()) {
                Text(
                    text = item.uname,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                )
            }

            val flashableAssets = item.release.assets.filter {
                it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".img", ignoreCase = true)
            }
            if (flashableAssets.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                flashableAssets.forEach { asset ->
                    val sha = item.shaMap[asset.name].orEmpty()
                    val isZip = asset.name.endsWith(".zip", ignoreCase = true)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "${asset.name} (${ReleaseParser.formatSizeCompact(asset.size)})",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isZip) {
                                Button(
                                    onClick = { onDownload(asset, sha, true) },
                                    enabled = hasRoot && !downloading,
                                ) {
                                    Text("Download & flash")
                                }
                            }
                            OutlinedButton(
                                onClick = { onDownload(asset, sha, false) },
                                enabled = !downloading,
                            ) {
                                Text("Download")
                            }
                            if (sha.length == 64) {
                                TextButton(onClick = { onCopySha(sha) }) {
                                    Text("Copy SHA-256")
                                }
                            }
                            if (hasPat) {
                                TextButton(onClick = { onDeleteAsset(asset) }) {
                                    Text("Delete", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                }
            }

            if (item.cleanNotes.isNotBlank() || hasPat) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (item.cleanNotes.isNotBlank()) {
                        TextButton(onClick = { notesExpanded = !notesExpanded }) {
                            Text(if (notesExpanded) "Hide notes" else "Show notes")
                        }
                    }
                    if (hasPat) {
                        TextButton(onClick = onDeleteRelease) {
                            Text("Delete release", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                if (notesExpanded && item.cleanNotes.isNotBlank()) {
                    Text(
                        text = item.cleanNotes.take(2400),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
