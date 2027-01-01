package com.dev.kaku.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.kaku.data.model.ReleaseAsset
import com.dev.kaku.data.model.ReleaseViewItem
import com.dev.kaku.data.parser.ReleaseParser

data class ReleasesTabState(
    val repo: String,
    val hasPat: Boolean,
    val hasRoot: Boolean,
    val detectedRomSource: String,
    val releases: List<ReleaseViewItem>,
    val releasesLoading: Boolean,
    val releasesError: String?,
    val releaseSearch: String,
    val releaseSourceFilter: String,
    val activeDownloadName: String?,
    val downloadProgress: Float,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReleasesTab(
    state: ReleasesTabState,
    vm: KakuViewModel,
) {
    val clipboard = LocalClipboardManager.current
    var showFilterSheet by remember { mutableStateOf(false) }
    var selectedReleaseId by remember { mutableStateOf<Long?>(null) }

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

    val selectedItem = remember(selectedReleaseId, state.releases) {
        selectedReleaseId?.let { id -> state.releases.firstOrNull { it.release.id == id } }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium))
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = state.releaseSearch,
                    onValueChange = vm::setReleaseSearch,
                    placeholder = { Text("Search tag, kernel, or asset") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                FilterChip(
                    selected = state.releaseSourceFilter != "All",
                    onClick = { showFilterSheet = true },
                    leadingIcon = { Icon(Icons.Rounded.FilterList, contentDescription = null) },
                    label = { Text(state.releaseSourceFilter) },
                )
            }
            if (state.detectedRomSource.isNotBlank()) {
                val hasMatch = state.releases.any { it.sourceLabel == state.detectedRomSource }
                val note = when {
                    state.releases.isEmpty() -> "Detected ROM: ${state.detectedRomSource}"
                    hasMatch && state.releaseSourceFilter == state.detectedRomSource ->
                        "Filtered to detected ROM: ${state.detectedRomSource}"
                    hasMatch -> "Detected ROM: ${state.detectedRomSource}"
                    else -> "Detected ROM: ${state.detectedRomSource} (no matching releases)"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = note,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (hasMatch && state.releaseSourceFilter != state.detectedRomSource) {
                        Text(
                            text = "Match ROM",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { vm.setReleaseSourceFilter(state.detectedRomSource) },
                        )
                    } else if (state.releaseSourceFilter != "All") {
                        Text(
                            text = "Show all",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable { vm.setReleaseSourceFilter("All") },
                        )
                    }
                }
            }
            state.activeDownloadName?.let { dlName ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Downloading $dlName", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.downloadProgress > 0f) {
                        LinearProgressIndicator(progress = { state.downloadProgress }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }

        // Overlay progress on the divider so the LazyColumn below never relayouts while sliding.
        Box(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AnimatedVisibility(
                visible = state.releasesLoading,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        if (state.releasesLoading) {
            Text(
                "Loading releases from ${state.repo}...",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
        } else if (!state.releasesError.isNullOrBlank()) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Could not load releases", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                Text(state.releasesError, style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = vm::refreshReleases) { Text("Retry") }
            }
        } else if (filtered.isEmpty()) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    if (state.releases.isEmpty()) "No published releases found" else "No matching releases",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    if (state.releases.isEmpty()) {
                        "Check the target repository in Settings or publish a release."
                    } else {
                        "Clear the search query or switch the ROM filter back to All."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(filtered, key = { it.release.id }) { item ->
                    ReleaseRow(
                        item = item,
                        onOpen = { selectedReleaseId = item.release.id },
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 20.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                }
                item { Spacer(Modifier.padding(bottom = 12.dp)) }
            }
        }
    }

    if (showFilterSheet) {
        ModalBottomSheet(onDismissRequest = { showFilterSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Filter by ROM", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    availableSources.forEach { src ->
                        FilterChip(
                            selected = state.releaseSourceFilter == src,
                            onClick = {
                                vm.setReleaseSourceFilter(src)
                                showFilterSheet = false
                            },
                            label = { Text(src) },
                        )
                    }
                }
            }
        }
    }

    selectedItem?.let { item ->
        ReleaseDetailSheet(
            item = item,
            hasRoot = state.hasRoot,
            hasPat = state.hasPat,
            downloading = state.activeDownloadName != null,
            onDownload = { asset, sha, flash ->
                selectedReleaseId = null
                vm.downloadReleaseAsset(asset, sha, flash)
            },
            onCopySha = { sha ->
                clipboard.setText(AnnotatedString(sha))
                vm.notifyUser("SHA-256 copied.")
            },
            onDeleteAsset = { asset ->
                selectedReleaseId = null
                vm.requestDeleteAsset(item.release.tagName, asset)
            },
            onDeleteRelease = {
                selectedReleaseId = null
                vm.requestDeleteRelease(item)
            },
            onDismiss = { selectedReleaseId = null },
        )
    }
}

@Composable
private fun ReleaseRow(
    item: ReleaseViewItem,
    onOpen: () -> Unit,
) {
    val assetCount = item.release.assets.count {
        it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".img", ignoreCase = true)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.release.name?.ifBlank { item.release.tagName } ?: item.release.tagName,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = 8.dp),
            )
            Text(
                text = item.publishedDate,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            text = (item.badges + listOfNotNull(assetCount.takeIf { it > 0 }?.let { "$it file${if (it == 1) "" else "s"}" })).joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.uname.isNotBlank()) {
            Text(
                text = item.uname,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReleaseDetailSheet(
    item: ReleaseViewItem,
    hasRoot: Boolean,
    hasPat: Boolean,
    downloading: Boolean,
    onDownload: (ReleaseAsset, String, Boolean) -> Unit,
    onCopySha: (String) -> Unit,
    onDeleteAsset: (ReleaseAsset) -> Unit,
    onDeleteRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    var notesExpanded by remember(item.release.id) { mutableStateOf(false) }
    val flashableAssets = item.release.assets.filter {
        it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".img", ignoreCase = true)
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    item.release.name?.ifBlank { item.release.tagName } ?: item.release.tagName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${item.release.tagName} · ${item.publishedDate} · ${item.badges.joinToString(" · ")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.uname.isNotBlank()) {
                    Text(
                        item.uname,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }

            if (flashableAssets.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                flashableAssets.forEachIndexed { idx, asset ->
                    if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    val sha = item.shaMap[asset.name].orEmpty()
                    val isZip = asset.name.endsWith(".zip", ignoreCase = true)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${asset.name} (${ReleaseParser.formatSizeCompact(asset.size)})",
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (isZip) {
                                Button(
                                    onClick = { onDownload(asset, sha, true) },
                                    enabled = hasRoot && !downloading,
                                ) {
                                    Text("Flash")
                                }
                            }
                            OutlinedButton(
                                onClick = { onDownload(asset, sha, false) },
                                enabled = !downloading,
                            ) {
                                Text("Download")
                            }
                            if (sha.length == 64) {
                                TextButton(onClick = { onCopySha(sha) }) { Text("Copy SHA-256") }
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
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (item.cleanNotes.isNotBlank()) {
                        TextButton(onClick = { notesExpanded = !notesExpanded }) {
                            Text(if (notesExpanded) "Hide notes" else "Release notes")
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
                        item.cleanNotes.take(2400),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
