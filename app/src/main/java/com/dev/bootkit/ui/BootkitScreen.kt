package com.dev.bootkit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.R
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.RebootTarget
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

private data class NavTabSpec(
    val label: String,
    val icon: ImageVector,
)

private val NAV_TABS = listOf(
    NavTabSpec("Flash", Icons.Rounded.Memory),
    NavTabSpec("Releases", Icons.Rounded.Inventory2),
    NavTabSpec("Actions", Icons.Rounded.PlayCircle),
    NavTabSpec("Settings", Icons.Rounded.Tune),
)

private val PagerSpringSpec = spring<Float>(
    dampingRatio = Spring.DampingRatioNoBouncy,
    stiffness = Spring.StiffnessMedium,
)

internal val LocalBottomBarPadding = staticCompositionLocalOf { 0.dp }

internal fun tabularStyle(base: TextStyle): TextStyle =
    base.copy(fontFeatureSettings = "tnum")

@Composable
fun BootkitRoot(
    state: BootkitUiState,
    vm: BootkitViewModel,
) {
    val snackbarHostState = remember { SnackbarHostState() }
    var showUpdatesSheet by remember { mutableStateOf(false) }
    var showChangelogSheet by remember { mutableStateOf(false) }
    var showRebootSheet by remember { mutableStateOf(false) }
    var pagesWarm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val jumpAlpha = remember { Animatable(1f) }
    val pagerState = rememberPagerState(
        initialPage = state.selectedTab.coerceIn(0, NAV_TABS.lastIndex),
        pageCount = { NAV_TABS.size },
    )
    var lastSyncedPage by remember { mutableIntStateOf(pagerState.settledPage) }
    val latestSelectedTab by rememberUpdatedState(state.selectedTab)

    val navigateToPage: (Int) -> Unit = { idx ->
        val target = idx.coerceIn(0, NAV_TABS.lastIndex)
        scope.launch {
            if (abs(pagerState.currentPage - target) == 1) {
                pagerState.animateScrollToPage(target, animationSpec = PagerSpringSpec)
            } else if (pagerState.currentPage != target || pagerState.isScrollInProgress) {
                // Fade briefly across non-adjacent jumps instead of whipping through unrelated tabs.
                jumpAlpha.snapTo(0.78f)
                pagerState.scrollToPage(target)
                jumpAlpha.animateTo(1f, tween(durationMillis = 150, easing = FastOutSlowInEasing))
            }
        }
    }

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

    // Only react to external tab changes (notification intents / in-tab shortcuts), never settledPage echoes.
    LaunchedEffect(state.selectedTab) {
        val target = state.selectedTab.coerceIn(0, NAV_TABS.lastIndex)
        if (target != lastSyncedPage) {
            lastSyncedPage = target
            navigateToPage(target)
        }
    }

    BootkitBackHandler(
        pagerState = pagerState,
        onBackToFlash = { navigateToPage(0) },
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
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val imeInsets = WindowInsets.ime
    val density = LocalDensity.current
    val imeOpen by remember(imeInsets, density) {
        derivedStateOf { imeInsets.getBottom(density) > 0 }
    }
    val floatingBarClearance = if (imeOpen) 12.dp else 76.dp + navBarBottom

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
        notificationsEnabled = state.workflowNotifyMode == NotifyMode.ALWAYS ||
            state.updateNotifyMode == NotifyMode.ALWAYS,
        fcmActive = state.pushStatus.fcmActive,
        themePreference = state.themePreference,
        dynamicColor = state.dynamicColor,
        updateInfo = state.updateInfo,
        updateChannel = state.updateChannel,
    )

    CompositionLocalProvider(LocalBottomBarPadding provides floatingBarClearance) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(horizontalInsets),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding(),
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

                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
                    )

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
                            .fillMaxWidth()
                            .graphicsLayer { alpha = jumpAlpha.value },
                    ) { page ->
                        when (page) {
                            0 -> SlotsTab(state = slotsState, vm = vm)
                            1 -> ReleasesTab(state = releasesState, vm = vm)
                            2 -> ActionsTab(state = actionsState, vm = vm)
                            3 -> SettingsTab(
                                state = settingsState,
                                vm = vm,
                                onOpenUpdates = { showUpdatesSheet = true },
                                onOpenChangelog = { showChangelogSheet = true },
                            )
                        }
                    }
                }

                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = floatingBarClearance),
                )

                AnimatedVisibility(
                    visible = !imeOpen,
                    enter = slideInVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                    ) { it } + fadeIn(tween(150)),
                    exit = slideOutVertically(
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMedium,
                        ),
                    ) { it } + fadeOut(tween(120)),
                    modifier = Modifier.align(Alignment.BottomCenter),
                ) {
                    BootkitBottomBar(
                        pagerState = pagerState,
                        hasActiveRun = hasActiveRun,
                        latestRunFailed = latestRunFailed,
                        onSelectTab = { idx ->
                            if (pagerState.targetPage != idx || pagerState.isScrollInProgress) {
                                navigateToPage(idx)
                            }
                        },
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

    if (showChangelogSheet) {
        ChangelogSheet(
            state = state,
            vm = vm,
            onDismiss = { showChangelogSheet = false },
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
            onConfirm = { secondary, useWorkflow -> vm.confirmPendingAction(secondary, useWorkflow) },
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
            hasPat = state.hasPat,
            isLoadingSchema = state.dispatchSchemaLoading,
            schemaError = state.dispatchSchemaError,
            onDismiss = vm::dismissDispatchDialog,
            onDispatch = { ref, inputs -> vm.dispatchWorkflow(wf, inputs, ref) },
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
    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f

    val dockSurface = cs.surfaceContainer.copy(alpha = 0.97f)
    val rimTop = if (isDark) cs.outlineVariant.copy(alpha = 0.6f) else Color.White.copy(alpha = 0.92f)
    val rimBottom = if (isDark) cs.outline.copy(alpha = 0.24f) else cs.outlineVariant.copy(alpha = 0.6f)
    val activePillBg = cs.primaryContainer.copy(alpha = if (isDark) 0.85f else 0.92f)
    val activePillBorder = cs.primary.copy(alpha = if (isDark) 0.30f else 0.20f)
    val selectedTint = cs.onPrimaryContainer
    val unselectedTint = cs.onSurfaceVariant
    val pagePos by remember(pagerState) {
        derivedStateOf {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, NAV_TABS.lastIndex.toFloat())
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = dockSurface,
            border = BorderStroke(0.75.dp, Brush.verticalGradient(listOf(rimTop, rimBottom))),
            shadowElevation = 0.dp,
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .padding(3.dp),
            ) {
                val slotWidth = maxWidth / NAV_TABS.size
                val slotWidthPx = with(density) { slotWidth.toPx() }
                // Track pager position in layout phase for 1:1 swipe sync with zero lag.
                Box(
                    modifier = Modifier
                        .offset {
                            val pos = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                .coerceIn(0f, NAV_TABS.lastIndex.toFloat())
                            IntOffset((pos * slotWidthPx).roundToInt(), 0)
                        }
                        .width(slotWidth)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(activePillBg)
                        .border(0.5.dp, activePillBorder, CircleShape),
                )
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    NAV_TABS.forEachIndexed { idx, spec ->
                        val selection = (1f - abs(pagePos - idx)).coerceIn(0f, 1f)
                        val selected = selection > 0.5f
                        val tint = lerp(unselectedTint, selectedTint, selection)
                        val iconScale = 1f + 0.05f * selection
                        val dotColor = if (idx == 2) {
                            when {
                                hasActiveRun -> cs.primary
                                latestRunFailed -> cs.error
                                else -> null
                            }
                        } else null
                        val tabA11y = when {
                            idx == 2 && hasActiveRun -> "${spec.label}, active run"
                            idx == 2 && latestRunFailed -> "${spec.label}, latest run failed"
                            else -> spec.label
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelectTab(idx) },
                                )
                                .semantics { contentDescription = tabA11y },
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(1.dp),
                            ) {
                                Box {
                                    Icon(
                                        imageVector = spec.icon,
                                        contentDescription = null,
                                        tint = tint,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .graphicsLayer {
                                                scaleX = iconScale
                                                scaleY = iconScale
                                            },
                                    )
                                    if (dotColor != null) {
                                        KitStatusDot(
                                            color = dotColor,
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 3.dp, y = (-2).dp),
                                        )
                                    }
                                }
                                Text(
                                    text = spec.label,
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = tint,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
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
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        ) {
            BootkitMonogram()
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Bootkit",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 19.sp),
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = when (visualTab) {
                    0 -> if (deviceCodename != "unknown") {
                        "$deviceCodename · ${if (deviceHasRoot) deviceRootLabel else "No root"}"
                    } else "Kernel workbench"
                    1, 2 -> repo
                    else -> "v${BuildConfig.VERSION_NAME}"
                }
                AnimatedContent(
                    targetState = subtitle,
                    transitionSpec = {
                        fadeIn(tween(150)).togetherWith(fadeOut(tween(120)))
                            .using(SizeTransform(clip = false))
                    },
                    label = "headerSubtitle",
                ) { text ->
                    Text(
                        text = text,
                        style = tabularStyle(MaterialTheme.typography.bodySmall),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            KitIconButton(
                icon = Icons.Rounded.SystemUpdate,
                contentDescription = if (hasAppUpdate) "App updates, update available" else "App updates",
                badgeColor = if (hasAppUpdate) MaterialTheme.colorScheme.primary else null,
                onClick = onOpenUpdates,
            )
            if (deviceHasRoot) {
                KitIconButton(
                    icon = Icons.Rounded.PowerSettingsNew,
                    contentDescription = "Reboot options",
                    onClick = onOpenReboot,
                )
            }
            AnimatedVisibility(
                visible = visualTab != 3,
                enter = fadeIn(tween(150)) + scaleIn(tween(150), initialScale = 0.88f),
                exit = fadeOut(tween(120)) + scaleOut(tween(120), targetScale = 0.88f),
            ) {
                KitIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "Refresh current view",
                    onClick = { onRefresh(visualTab) },
                )
            }
        }
    }
}

@Composable
private fun BootkitMonogram() {
    Box(
        modifier = Modifier.size(28.dp),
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
