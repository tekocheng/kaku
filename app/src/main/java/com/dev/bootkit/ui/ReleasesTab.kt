package com.dev.bootkit.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Publish
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.bootkit.data.model.ReleaseAsset
import com.dev.bootkit.data.model.ReleaseViewItem
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors
import kotlin.math.roundToInt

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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ReleasesTab(
    state: ReleasesTabState,
    vm: BootkitViewModel,
) {
    val clipboard = LocalClipboardManager.current
    val bottomClearance = LocalBottomBarPadding.current
    var showFilterSheet by remember { mutableStateOf(false) }
    var selectedReleaseId by remember { mutableStateOf<Long?>(null) }
    var editingReleaseId by remember { mutableStateOf<Long?>(null) }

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
    val editingItem = remember(editingReleaseId, state.releases) {
        editingReleaseId?.let { id -> state.releases.firstOrNull { it.release.id == id } }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Height-matched search input and ROM filter trigger (44dp minimum tap targets).
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 12.dp, end = if (state.releaseSearch.isNotEmpty()) 0.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            if (state.releaseSearch.isEmpty()) {
                                Text(
                                    text = "Search tag, kernel, or asset",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            BasicTextField(
                                value = state.releaseSearch,
                                onValueChange = vm::setReleaseSearch,
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    color = MaterialTheme.colorScheme.onSurface,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        if (state.releaseSearch.isNotEmpty()) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.Button) { vm.setReleaseSearch("") }
                                    .semantics { contentDescription = "Clear search" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                val filterActive = state.releaseSourceFilter != "All"
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (filterActive) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        0.75.dp,
                        if (filterActive) {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                        } else {
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                        },
                    ),
                    modifier = Modifier
                        .height(44.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { showFilterSheet = true },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = null,
                            tint = if (filterActive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = state.releaseSourceFilter,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = if (filterActive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                        )
                    }
                }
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
                val actionLabel = when {
                    hasMatch && state.releaseSourceFilter != state.detectedRomSource -> "Match ROM"
                    state.releaseSourceFilter != "All" -> "Show all"
                    else -> null
                }
                KitNoticeBanner(
                    message = note,
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    actionLabel = actionLabel,
                    onAction = when {
                        hasMatch && state.releaseSourceFilter != state.detectedRomSource -> {
                            { vm.setReleaseSourceFilter(state.detectedRomSource) }
                        }
                        state.releaseSourceFilter != "All" -> {
                            { vm.setReleaseSourceFilter("All") }
                        }
                        else -> null
                    },
                )
            }

            state.activeDownloadName?.let { dlName ->
                KitPanel {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Downloading $dlName",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f).padding(end = 8.dp),
                            )
                            if (state.downloadProgress > 0f) {
                                Text(
                                    text = "${(state.downloadProgress * 100f).roundToInt()}%",
                                    style = tabularStyle(MaterialTheme.typography.labelSmall),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        if (state.downloadProgress > 0f) {
                            LinearProgressIndicator(progress = { state.downloadProgress }, modifier = Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }

        KitDivider(insetStart = 0.dp, insetEnd = 0.dp)

        PullToRefreshBox(
            isRefreshing = state.releasesLoading,
            onRefresh = vm::refreshReleases,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            when {
                state.releasesLoading && state.releases.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        KitPanel {
                            Text(
                                "Loading releases from ${state.repo}...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(16.dp),
                            )
                        }
                    }
                }
                !state.releasesError.isNullOrBlank() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        KitPanel {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Text(
                                    "Could not load releases",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.error,
                                )
                                Text(
                                    state.releasesError,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                KitTonalButton(text = "Retry", onClick = vm::refreshReleases)
                            }
                        }
                    }
                }
                filtered.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        KitPanel {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    if (state.releases.isEmpty()) "No published releases found" else "No matching releases",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    if (state.releases.isEmpty()) {
                                        "Check the target repository in Settings or publish a release first."
                                    } else {
                                        "Clear the search query or switch the ROM filter back to All."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (state.releases.isNotEmpty() && (state.releaseSearch.isNotBlank() || state.releaseSourceFilter != "All")) {
                                    KitTonalButton(
                                        text = "Clear filters",
                                        onClick = {
                                            vm.setReleaseSearch("")
                                            vm.setReleaseSourceFilter("All")
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = 12.dp,
                            bottom = bottomClearance,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(filtered, key = { it.release.id }) { item ->
                            ReleaseCard(
                                item = item,
                                onOpen = { selectedReleaseId = item.release.id },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showFilterSheet = false },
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
                    "Filter by ROM source",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
                KitPanel {
                    FlowRow(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        availableSources.forEach { src ->
                            FilterChip(
                                selected = state.releaseSourceFilter == src,
                                onClick = {
                                    vm.setReleaseSourceFilter(src)
                                    showFilterSheet = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                label = { Text(src) },
                            )
                        }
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
                vm.downloadReleaseAsset(asset, sha, flash, isDraftRelease = item.release.draft)
            },
            onCopySha = { sha ->
                clipboard.setText(AnnotatedString(sha))
                vm.notifyUser("SHA-256 copied.")
            },
            onEditRelease = {
                selectedReleaseId = null
                editingReleaseId = item.release.id
            },
            onPromoteRelease = {
                selectedReleaseId = null
                vm.requestPromoteRelease(item)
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

    editingItem?.let { item ->
        EditReleaseDialog(
            item = item,
            onDismiss = { editingReleaseId = null },
            onSave = { title, notes, prerelease ->
                editingReleaseId = null
                vm.updateReleaseDetails(item, title, notes, prerelease)
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReleaseCard(
    item: ReleaseViewItem,
    onOpen: () -> Unit,
) {
    val sem = LocalBootkitSemanticColors.current
    val assetCount = item.release.assets.count {
        it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".img", ignoreCase = true)
    }
    KitPanel(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onOpen),
    ) {
        Column(
            modifier = Modifier.padding(15.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = item.release.name?.ifBlank { item.release.tagName } ?: item.release.tagName,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                )
                Text(
                    text = item.publishedDate,
                    style = tabularStyle(MaterialTheme.typography.labelSmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.sourceLabel.isNotBlank() && item.sourceLabel != "All") {
                    KitTag(
                        label = item.sourceLabel,
                        containerColor = MaterialTheme.colorScheme.primaryContainer,
                        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
                if (item.managerLabel.isNotBlank()) {
                    KitTag(
                        label = item.managerLabel,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (item.kmiStatus.isNotBlank()) {
                    val kmiOk = item.kmiStatus.contains("pass", ignoreCase = true) ||
                        item.kmiStatus.contains("match", ignoreCase = true) ||
                        item.kmiStatus.contains("ok", ignoreCase = true)
                    val kmiWarn = item.kmiStatus.contains("warn", ignoreCase = true) ||
                        item.kmiStatus.contains("drift", ignoreCase = true)
                    KitTag(
                        label = "KMI ${item.kmiStatus}",
                        containerColor = when {
                            kmiOk -> sem.okContainer
                            kmiWarn -> sem.warningContainer
                            else -> MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        contentColor = when {
                            kmiOk -> sem.onOkContainer
                            kmiWarn -> sem.onWarningContainer
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                item.badges
                    .filter { it != item.sourceLabel && it != item.managerLabel && !it.startsWith("KMI", ignoreCase = true) }
                    .forEach { badge ->
                        val isWarning = badge.equals("Beta", ignoreCase = true) || badge.equals("Draft", ignoreCase = true)
                        KitTag(
                            label = badge,
                            containerColor = if (isWarning) sem.warningContainer else MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = if (isWarning) sem.onWarningContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                if (assetCount > 0) {
                    KitTag(
                        label = "$assetCount file${if (assetCount == 1) "" else "s"}",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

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
    onEditRelease: () -> Unit,
    onPromoteRelease: () -> Unit,
    onDeleteAsset: (ReleaseAsset) -> Unit,
    onDeleteRelease: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sem = LocalBootkitSemanticColors.current
    var notesExpanded by remember(item.release.id) { mutableStateOf(false) }
    val flashableAssets = item.release.assets.filter {
        it.name.endsWith(".zip", ignoreCase = true) || it.name.endsWith(".img", ignoreCase = true)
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
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        item.release.name?.ifBlank { item.release.tagName } ?: item.release.tagName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    if (item.release.draft || item.release.prerelease) {
                        KitTag(
                            label = if (item.release.draft) "Draft" else "Pre-release",
                            containerColor = sem.warningContainer,
                            contentColor = sem.onWarningContainer,
                        )
                    }
                }
                Text(
                    listOf(item.release.tagName.ifBlank { "untagged" }, item.publishedDate)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    style = tabularStyle(MaterialTheme.typography.bodySmall),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (item.uname.isNotBlank()) {
                    Text(
                        item.uname,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (hasPat && (item.release.draft || item.release.prerelease)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    KitPrimaryButton(
                        text = if (item.release.draft) "Publish draft" else "Promote to stable",
                        icon = Icons.Rounded.Publish,
                        onClick = onPromoteRelease,
                    )
                    KitTonalButton(
                        text = "Edit caption",
                        icon = Icons.Rounded.Edit,
                        onClick = onEditRelease,
                    )
                }
            }

            if (flashableAssets.isNotEmpty()) {
                KitPanel {
                    flashableAssets.forEachIndexed { idx, asset ->
                        if (idx > 0) KitDivider()
                        val sha = item.shaMap[asset.name].orEmpty()
                        val isZip = asset.name.endsWith(".zip", ignoreCase = true)
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    asset.name,
                                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    ReleaseParser.formatSizeCompact(asset.size) +
                                        if (sha.length == 64) " · SHA-256 verified available" else "",
                                    style = tabularStyle(MaterialTheme.typography.labelSmall),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (isZip) {
                                    KitPrimaryButton(
                                        text = "Flash",
                                        icon = Icons.Rounded.SystemUpdateAlt,
                                        onClick = { onDownload(asset, sha, true) },
                                        enabled = hasRoot && !downloading,
                                    )
                                }
                                KitTonalButton(
                                    text = "Download",
                                    icon = Icons.Rounded.Download,
                                    onClick = { onDownload(asset, sha, false) },
                                    enabled = !downloading,
                                )
                                if (sha.length == 64) {
                                    KitQuietButton(
                                        text = "SHA-256",
                                        icon = Icons.Rounded.ContentCopy,
                                        onClick = { onCopySha(sha) },
                                    )
                                }
                                if (hasPat) {
                                    KitQuietButton(
                                        text = "Delete",
                                        icon = Icons.Rounded.DeleteOutline,
                                        color = MaterialTheme.colorScheme.error,
                                        onClick = { onDeleteAsset(asset) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (item.cleanNotes.isNotBlank() || hasPat) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.cleanNotes.isNotBlank()) {
                        KitQuietButton(
                            text = if (notesExpanded) "Hide notes" else "Release notes",
                            onClick = { notesExpanded = !notesExpanded },
                        )
                    }
                    if (hasPat && !item.release.draft && !item.release.prerelease) {
                        KitQuietButton(
                            text = "Edit caption",
                            icon = Icons.Rounded.Edit,
                            onClick = onEditRelease,
                        )
                    }
                    if (hasPat) {
                        KitQuietButton(
                            text = "Delete release",
                            icon = Icons.Rounded.DeleteOutline,
                            color = MaterialTheme.colorScheme.error,
                            onClick = onDeleteRelease,
                        )
                    }
                }
                if (notesExpanded && item.cleanNotes.isNotBlank()) {
                    KitPanel {
                        Text(
                            item.cleanNotes.take(2400),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditReleaseDialog(
    item: ReleaseViewItem,
    onDismiss: () -> Unit,
    onSave: (title: String, cleanNotes: String, prerelease: Boolean) -> Unit,
) {
    var titleDraft by remember(item.release.id) {
        mutableStateOf(item.release.name?.ifBlank { item.release.tagName } ?: item.release.tagName)
    }
    var notesDraft by remember(item.release.id) { mutableStateOf(item.cleanNotes) }
    var prereleaseDraft by remember(item.release.id) { mutableStateOf(item.release.prerelease) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit release", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Title") },
                    singleLine = true,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notesDraft,
                    onValueChange = { notesDraft = it },
                    label = { Text("Caption / release notes") },
                    supportingText = { Text("Hidden audit markers are preserved automatically.") },
                    minLines = 4,
                    maxLines = 10,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Pre-release", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Mark as beta/testing build",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prereleaseDraft,
                        onCheckedChange = { prereleaseDraft = it },
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(
                enabled = titleDraft.isNotBlank(),
                shape = RoundedCornerShape(10.dp),
                onClick = { onSave(titleDraft, notesDraft, prereleaseDraft) },
            ) {
                Text("Save")
            }
        },
    )
}
