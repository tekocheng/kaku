package com.dev.bootkit.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Settings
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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.R
import com.dev.bootkit.data.model.BootImageInspection
import com.dev.bootkit.data.model.RebootTarget
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.parser.ReleaseParser

private data class NavTabSpec(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val NAV_TABS = listOf(
    NavTabSpec("Flash", Icons.Filled.Memory, Icons.Outlined.Memory),
    NavTabSpec("Releases", Icons.Filled.Inventory2, Icons.Outlined.Inventory2),
    NavTabSpec("Actions", Icons.Filled.PlayCircle, Icons.Outlined.PlayCircle),
    NavTabSpec("Settings", Icons.Filled.Settings, Icons.Outlined.Settings),
)

private val PagerSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMedium,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BootkitRoot(
    state: BootkitUiState,
    vm: BootkitViewModel,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showUpdatesSheet by remember { mutableStateOf(false) }
    var showRebootSheet by remember { mutableStateOf(false) }
    var pagesWarm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(
        initialPage = state.selectedTab.coerceIn(0, NAV_TABS.lastIndex),
        pageCount = { NAV_TABS.size },
    )
    var lastSyncedPage by remember { mutableIntStateOf(pagerState.settledPage) }
    val latestSelectedTab by rememberUpdatedState(state.selectedTab)

    // Warm sibling pages after first frame so swipes never stall during initial launch.
    LaunchedEffect(Unit) { pagesWarm = true }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }
            .distinctUntilChanged()
            .collect { settled ->
                lastSyncedPage = settled
                if (settled != latestSelectedTab) vm.selectTab(settled)
            }
    }

    // Only react to external tab changes (notification intents), never settledPage echoes.
    LaunchedEffect(state.selectedTab) {
        val target = state.selectedTab.coerceIn(0, NAV_TABS.lastIndex)
        if (target != lastSyncedPage) {
            pagerState.animateScrollToPage(target, animationSpec = PagerSpringSpec)
        }
    }

    BootkitBackHandler(
        pagerState = pagerState,
        onBackToFlash = {
            scope.launch { pagerState.animateScrollToPage(0, animationSpec = PagerSpringSpec) }
        },
    )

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
    val horizontalInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Horizontal)
    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    val imeOpen by remember(imeInsets, density) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }

    val slotsState = SlotsTabState(
        device = state.device,
        slots = state.slots,
        backups = state.backups,
        deviceLoading = state.deviceLoading,
        deviceError = state.deviceError,
    )
    val releasesState = ReleasesTabState(
        repo = state.repo,
        hasPat = state.hasPat,
        hasRoot = state.device.hasRoot,
        detectedRomSource = state.device.detectedRomSource,
        releases = state.releases,
        releasesLoading = state.releasesLoading,
        releasesError = state.releasesError,
        releaseSearch = state.releaseSearch,
        releaseSourceFilter = state.releaseSourceFilter,
        activeDownloadName = state.activeDownloadName,
        downloadProgress = state.downloadProgress,
    )
    val actionsState = ActionsTabState(
        repo = state.repo,
        hasPat = state.hasPat,
        runs = state.runs,
        workflows = state.workflows,
        actionsLoading = state.actionsLoading,
        runsError = state.runsError,
        workflowsError = state.workflowsError,
        workflowCategoryFilter = state.workflowCategoryFilter,
        jobsByRunId = state.jobsByRunId,
        loadingJobsRunId = state.loadingJobsRunId,
    )
    val settingsState = SettingsTabState(
        repo = state.repo,
        hasPat = state.hasPat,
        tokenStatus = state.tokenStatus,
        tokenChecking = state.tokenChecking,
        workflowNotifyMode = state.workflowNotifyMode,
        updateNotifyMode = state.updateNotifyMode,
        themePreference = state.themePreference,
        dynamicColor = state.dynamicColor,
        updateInfo = state.updateInfo,
        updateChannel = state.updateChannel,
    )

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            AnimatedVisibility(
                visible = !imeOpen,
                enter = expandVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeIn(tween(150)),
                exit = shrinkVertically(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium)) + fadeOut(tween(120)),
            ) {
                BootkitBottomBar(
                    pagerState = pagerState,
                    hasActiveRun = hasActiveRun,
                    latestRunFailed = latestRunFailed,
                    onSelectTab = { idx ->
                        if (pagerState.targetPage != idx || pagerState.isScrollInProgress) {
                            scope.launch { pagerState.animateScrollToPage(idx, animationSpec = PagerSpringSpec) }
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .statusBarsPadding()
                .windowInsetsPadding(horizontalInsets),
        ) {
            BootkitTopBar(
                pagerState = pagerState,
                deviceCodename = state.device.codename,
                deviceHasRoot = state.device.hasRoot,
                deviceRootLabel = state.device.rootLabel,
                repo = state.repo,
                hasAppUpdate = hasAppUpdate,
                onOpenUpdates = { showUpdatesSheet = true },
                onOpenReboot = { showRebootSheet = true },
                onRefresh = { tab ->
                    when (tab) {
                        0 -> vm.refreshDevice()
                        1 -> vm.refreshReleases()
                        2 -> vm.refreshActions()
                    }
                },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = if (pagesWarm) 3 else 0,
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pagerState,
                    snapPositionalThreshold = 0.25f,
                    snapAnimationSpec = PagerSpringSpec,
                ),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) { page ->
                when (page) {
                    0 -> SlotsTab(state = slotsState, vm = vm)
                    1 -> ReleasesTab(state = releasesState, vm = vm)
                    2 -> ActionsTab(state = actionsState, vm = vm)
                    3 -> SettingsTab(
                        state = settingsState,
                        vm = vm,
                        onOpenUpdates = { showUpdatesSheet = true },
                    )
                }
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
private fun BootkitBackHandler(
    pagerState: PagerState,
    onBackToFlash: () -> Unit,
) {
    val canGoBack by remember(pagerState) { derivedStateOf { pagerState.targetPage != 0 } }
    BackHandler(enabled = canGoBack, onBack = onBackToFlash)
}

@Composable
private fun BootkitBottomBar(
    pagerState: PagerState,
    hasActiveRun: Boolean,
    latestRunFailed: Boolean,
    onSelectTab: (Int) -> Unit,
) {
    val visualTab by remember(pagerState) { derivedStateOf { pagerState.targetPage } }
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        windowInsets = NavigationBarDefaults.windowInsets.union(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
    ) {
        NAV_TABS.forEachIndexed { idx, spec ->
            val selected = visualTab == idx
            val dotColor = if (idx == 2) {
                when {
                    hasActiveRun -> MaterialTheme.colorScheme.primary
                    latestRunFailed -> MaterialTheme.colorScheme.error
                    else -> null
                }
            } else null
            val tabA11y = when {
                idx == 2 && hasActiveRun -> "${spec.label}, active run"
                idx == 2 && latestRunFailed -> "${spec.label}, latest run failed"
                else -> spec.label
            }
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(idx) },
                modifier = Modifier.semantics { contentDescription = tabA11y },
                icon = {
                    BadgedBox(
                        badge = {
                            if (dotColor != null) {
                                Badge(containerColor = dotColor)
                            }
                        },
                    ) {
                        Icon(
                            imageVector = if (selected) spec.selectedIcon else spec.unselectedIcon,
                            contentDescription = null,
                        )
                    }
                },
                label = {
                    Text(
                        text = spec.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
            )
        }
    }
}

@Composable
private fun BootkitTopBar(
    pagerState: PagerState,
    deviceCodename: String,
    deviceHasRoot: Boolean,
    deviceRootLabel: String,
    repo: String,
    hasAppUpdate: Boolean,
    onOpenUpdates: () -> Unit,
    onOpenReboot: () -> Unit,
    onRefresh: (Int) -> Unit,
) {
    val visualTab by remember(pagerState) { derivedStateOf { pagerState.targetPage } }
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
            BootkitMonogram()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bootkit",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                val subtitle = when (visualTab) {
                    0 -> if (deviceCodename != "unknown") {
                        "$deviceCodename · ${if (deviceHasRoot) deviceRootLabel else "No root"}"
                    } else "Kernel flasher"
                    1, 2 -> repo
                    else -> "v${BuildConfig.VERSION_NAME}"
                }
                AnimatedContent(
                    targetState = subtitle,
                    transitionSpec = { fadeIn(tween(150)) togetherWith fadeOut(tween(120)) },
                    label = "headerSubtitle",
                ) { text ->
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onOpenUpdates) {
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
            if (deviceHasRoot) {
                IconButton(onClick = onOpenReboot) {
                    Icon(
                        imageVector = Icons.Rounded.PowerSettingsNew,
                        contentDescription = "Reboot options",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            AnimatedVisibility(
                visible = visualTab != 3,
                enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.85f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.85f),
            ) {
                IconButton(onClick = { onRefresh(visualTab) }) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh current view",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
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
    state: BootkitUiState,
    vm: BootkitViewModel,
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
                                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/tekocheng/bootkit/releases")),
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
private fun BootkitMonogram() {
    Box(
        modifier = Modifier.size(26.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_bootkit_mark),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp),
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
