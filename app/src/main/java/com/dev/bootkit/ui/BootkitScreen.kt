package com.dev.bootkit.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.R
import com.dev.bootkit.data.model.BootImageInspection
import com.dev.bootkit.data.model.RebootTarget
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors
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

@OptIn(ExperimentalMaterial3Api::class)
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
        workflowNotifyMode = state.workflowNotifyMode,
        updateNotifyMode = state.updateNotifyMode,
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
            hasPat = state.hasPat,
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

@Composable
internal fun KitSectionLabel(
    text: String,
    modifier: Modifier = Modifier,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 4.dp, top = 16.dp, bottom = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke()
    }
}

@Composable
internal fun KitPanel(
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
    ) {
        Box {
            Column(content = content)
            KitOverlayProgress(
                visible = loading,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        }
    }
}

@Composable
internal fun KitOverlayProgress(
    visible: Boolean,
    modifier: Modifier = Modifier,
) {
    androidx.compose.animation.AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(140)),
        exit = fadeOut(tween(180)),
        modifier = modifier.fillMaxWidth(),
    ) {
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .height(3.dp),
        )
    }
}

@Composable
internal fun KitDivider(
    insetStart: Dp = 16.dp,
    insetEnd: Dp = 16.dp,
) {
    HorizontalDivider(
        modifier = Modifier.padding(start = insetStart, end = insetEnd),
        thickness = 0.5.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f),
    )
}

@Composable
internal fun KitTag(
    label: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    dotColor: Color? = null,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (dotColor != null) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(dotColor),
                )
            }
            Text(
                text = label,
                style = tabularStyle(MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)),
                fontWeight = FontWeight.Medium,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun KitStatusDot(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(7.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
internal fun <T> KitSegmentedSwitch(
    items: List<T>,
    selectedItem: T,
    labelOf: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    val selectedIdx = items.indexOf(selectedItem).coerceAtLeast(0)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = modifier.fillMaxWidth(),
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(3.dp),
        ) {
            val slotWidth = maxWidth / items.size.coerceAtLeast(1)
            val offset by animateDpAsState(
                targetValue = slotWidth * selectedIdx,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                label = "segmentIndicator",
            )
            Surface(
                modifier = Modifier
                    .offset { IntOffset(offset.roundToPx(), 0) }
                    .width(slotWidth)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(9.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
            ) {}
            Row(modifier = Modifier.fillMaxSize()) {
                items.forEach { item ->
                    val selected = item == selectedItem
                    val textColor by animateColorAsState(
                        targetValue = if (selected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        animationSpec = tween(160, easing = FastOutSlowInEasing),
                        label = "segmentTextColor",
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(item) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = labelOf(item),
                            style = tabularStyle(MaterialTheme.typography.labelMedium),
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun KitPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onPrimary,
) {
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = containerColor,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = contentColor, modifier = Modifier.size(17.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontWeight = FontWeight.SemiBold,
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun KitTonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    accentColor: Color? = null,
) {
    val fg = accentColor ?: MaterialTheme.colorScheme.onSurface
    val borderColor = accentColor?.copy(alpha = 0.5f) ?: MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    Surface(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(0.75.dp, borderColor),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(17.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                fontWeight = FontWeight.Medium,
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun KitQuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
                fontWeight = FontWeight.SemiBold,
                color = color,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun KitIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badgeColor: Color? = null,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Box(
        modifier = modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Box(
                modifier = Modifier.padding(9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(18.dp),
                )
                if (badgeColor != null) {
                    KitStatusDot(
                        color = badgeColor,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = 2.dp, y = (-2).dp),
                    )
                }
            }
        }
    }
}

@Composable
internal fun KitMenuRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    leadingTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leadingIcon != null) {
            Icon(
                imageVector = leadingIcon,
                contentDescription = null,
                tint = leadingTint,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = tabularStyle(MaterialTheme.typography.bodySmall),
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
                tint = MaterialTheme.colorScheme.outline,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun KitNoticeBanner(
    message: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(
                start = 14.dp,
                end = if (actionLabel != null) 6.dp else 14.dp,
                top = 8.dp,
                bottom = 8.dp,
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = contentColor,
                modifier = Modifier.weight(1f),
            )
            if (actionLabel != null && onAction != null) {
                KitQuietButton(
                    text = actionLabel,
                    onClick = onAction,
                    color = contentColor,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpdatesSheet(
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
private fun ChangelogSheet(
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
private fun RebootSheet(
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
        title = { Text(title, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(body, style = MaterialTheme.typography.bodyMedium)
                if (pending is PendingConfirm.DeleteRelease) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 44.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { deleteTagChecked = !deleteTagChecked },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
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
private fun TaskLogDialog(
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
private fun BootInspectDialog(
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
