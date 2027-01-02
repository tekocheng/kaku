package com.dev.bootkit.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.bootkit.data.model.WorkflowDefinition
import com.dev.bootkit.data.model.WorkflowInputType
import com.dev.bootkit.data.model.WorkflowJobSummary
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.parser.WorkflowSchemaParser
import com.dev.bootkit.ui.theme.LocalBootkitSemanticColors

data class ActionsTabState(
    val repo: String,
    val hasPat: Boolean,
    val runs: List<WorkflowRunSummary>,
    val workflows: List<WorkflowDefinition>,
    val actionsLoading: Boolean,
    val runsError: String?,
    val workflowsError: String?,
    val workflowCategoryFilter: String,
    val jobsByRunId: Map<Long, List<WorkflowJobSummary>>,
    val loadingJobsRunId: Long?,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ActionsTab(
    state: ActionsTabState,
    vm: BootkitViewModel,
) {
    val context = LocalContext.current
    val bottomClearance = LocalBottomBarPadding.current
    val openUrl: (String) -> Unit = { raw ->
        if (raw.startsWith("https://github.com/")) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw))) }
        }
    }
    var section by remember { mutableStateOf(0) }
    var selectedRunId by remember { mutableStateOf<Long?>(null) }

    val categories = remember(state.workflows) {
        val present = state.workflows.map { it.category }.toSet()
        listOf("All") + WorkflowSchemaParser.WORKFLOW_CATEGORIES.drop(1).filter { it in present }
    }
    val filteredWorkflows = remember(state.workflows, state.workflowCategoryFilter) {
        if (state.workflowCategoryFilter == "All") state.workflows
        else state.workflows.filter { it.category == state.workflowCategoryFilter }
    }
    val selectedRun = remember(selectedRunId, state.runs) {
        selectedRunId?.let { id -> state.runs.firstOrNull { it.id == id } }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .animateContentSize(spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KitSegmentedSwitch(
                items = listOf(0, 1),
                selectedItem = section,
                labelOf = {
                    if (it == 0) "Runs (${state.runs.size})" else "Workflows (${state.workflows.size})"
                },
                onSelect = { section = it },
            )
            if (!state.hasPat) {
                KitNoticeBanner(
                    message = "Read-only mode. Add a GitHub PAT in Settings to dispatch, cancel, or rerun.",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    actionLabel = "Set PAT",
                    onAction = { vm.selectTab(3) },
                )
            }
            if (section == 1 && state.workflows.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    categories.forEach { cat ->
                        FilterChip(
                            selected = state.workflowCategoryFilter == cat,
                            onClick = { vm.setWorkflowCategoryFilter(cat) },
                            shape = RoundedCornerShape(10.dp),
                            label = { Text(cat, style = MaterialTheme.typography.labelMedium) },
                        )
                    }
                }
            }
        }

        KitDivider(insetStart = 0.dp, insetEnd = 0.dp)

        PullToRefreshBox(
            isRefreshing = state.actionsLoading,
            onRefresh = vm::refreshActions,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            AnimatedContent(
                targetState = section,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 5 * dir } + fadeIn(tween(180)))
                        .togetherWith(slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 5 * dir } + fadeOut(tween(140)))
                },
                modifier = Modifier.fillMaxSize(),
                label = "actionsSection",
            ) { activeSection ->
                if (activeSection == 0) {
                    when {
                        !state.runsError.isNullOrBlank() -> {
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
                                            "Could not load recent runs",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        Text(
                                            state.runsError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        KitTonalButton(text = "Retry runs", onClick = vm::refreshActions)
                                    }
                                }
                            }
                        }
                        !state.actionsLoading && state.runs.isEmpty() -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(16.dp),
                            ) {
                                KitPanel {
                                    Column(
                                        modifier = Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text("No workflow runs yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        Text(
                                            "No runs returned for ${state.repo}. Switch to Workflows to trigger one.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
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
                                items(state.runs, key = { it.id }) { run ->
                                    RunCard(
                                        run = run,
                                        onClick = { selectedRunId = run.id },
                                    )
                                }
                            }
                        }
                    }
                } else {
                    when {
                        !state.workflowsError.isNullOrBlank() -> {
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
                                            "Could not load workflows",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.error,
                                        )
                                        Text(
                                            state.workflowsError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                        KitTonalButton(text = "Retry workflows", onClick = vm::refreshActions)
                                    }
                                }
                            }
                        }
                        !state.actionsLoading && filteredWorkflows.isEmpty() -> {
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
                                        Text("No workflows in this category", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        if (state.workflowCategoryFilter != "All") {
                                            KitTonalButton(
                                                text = "Show all categories",
                                                onClick = { vm.setWorkflowCategoryFilter("All") },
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
                                items(filteredWorkflows, key = { it.fileName }) { wf ->
                                    WorkflowCard(
                                        wf = wf,
                                        hasPat = state.hasPat,
                                        onOpenDispatch = { vm.openWorkflowDispatch(wf) },
                                        onOpenUrl = openUrl,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    selectedRun?.let { run ->
        RunDetailSheet(
            run = run,
            hasPat = state.hasPat,
            jobs = state.jobsByRunId[run.id],
            loadingJobs = state.loadingJobsRunId == run.id,
            onLoadJobs = { vm.loadJobsForRun(run.id) },
            onOpenUrl = openUrl,
            onCancel = { vm.cancelRun(run.id) },
            onRerun = { failedOnly -> vm.rerunRun(run.id, failedOnly) },
            onDismiss = { selectedRunId = null },
        )
    }
}

@Composable
private fun runStatusColors(status: String, conclusion: String?): Triple<Color, Color, Color> {
    val cs = MaterialTheme.colorScheme
    val sem = LocalBootkitSemanticColors.current
    val active = status == "queued" || status == "in_progress" || status == "waiting"
    val isFailure = conclusion == "failure" || conclusion == "timed_out"
    val isSuccess = conclusion == "success"
    val isCancelled = conclusion == "cancelled" || conclusion == "skipped"
    return when {
        active -> Triple(cs.primaryContainer, cs.onPrimaryContainer, cs.primary)
        isSuccess -> Triple(sem.okContainer, sem.onOkContainer, sem.ok)
        isFailure -> Triple(cs.errorContainer, cs.onErrorContainer, cs.error)
        isCancelled -> Triple(sem.warningContainer, sem.onWarningContainer, sem.warning)
        else -> Triple(cs.surfaceContainerHigh, cs.onSurfaceVariant, cs.outline)
    }
}

private fun formatRunOutcome(status: String, conclusion: String?): String {
    val raw = conclusion?.takeIf { it.isNotBlank() } ?: status
    return raw.replace('_', ' ').replaceFirstChar { it.uppercase() }
}

@Composable
private fun RunCard(
    run: WorkflowRunSummary,
    onClick: () -> Unit,
) {
    val (bg, fg, dot) = runStatusColors(run.status, run.conclusion)
    val outcomeLabel = formatRunOutcome(run.status, run.conclusion)

    KitPanel(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = run.displayTitle.ifBlank { run.name },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                )
                KitTag(
                    label = outcomeLabel,
                    containerColor = bg,
                    contentColor = fg,
                    dotColor = dot,
                )
            }
            Text(
                text = "#${run.runNumber} · ${run.headBranch} · ${run.headSha.take(7)} · ${run.event}",
                style = tabularStyle(MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun WorkflowCard(
    wf: WorkflowDefinition,
    hasPat: Boolean,
    onOpenDispatch: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    KitPanel(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(role = Role.Button, onClick = onOpenDispatch),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 15.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(
                    wf.displayName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    KitTag(
                        label = wf.category,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        wf.fileName,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (wf.htmlUrl.startsWith("https://github.com/")) {
                    KitIconButton(
                        icon = Icons.Rounded.OpenInBrowser,
                        contentDescription = "Open ${wf.displayName} on GitHub",
                        onClick = { onOpenUrl(wf.htmlUrl) },
                    )
                }
                if (hasPat) {
                    KitPrimaryButton(
                        text = "Run",
                        icon = Icons.Rounded.PlayArrow,
                        onClick = onOpenDispatch,
                    )
                } else {
                    KitTonalButton(
                        text = "Inspect",
                        onClick = onOpenDispatch,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RunDetailSheet(
    run: WorkflowRunSummary,
    hasPat: Boolean,
    jobs: List<WorkflowJobSummary>?,
    loadingJobs: Boolean,
    onLoadJobs: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCancel: () -> Unit,
    onRerun: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    LaunchedEffect(run.id, run.updatedAt) {
        if (!loadingJobs) onLoadJobs()
    }
    val active = run.status == "queued" || run.status == "in_progress" || run.status == "waiting"
    val isFailure = run.conclusion == "failure" || run.conclusion == "timed_out" || run.conclusion == "cancelled"
    val (bg, fg, dot) = runStatusColors(run.status, run.conclusion)
    val outcomeLabel = formatRunOutcome(run.status, run.conclusion)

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
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        run.displayTitle.ifBlank { run.name },
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                    )
                    KitTag(label = outcomeLabel, containerColor = bg, contentColor = fg, dotColor = dot)
                }
                Text(
                    "#${run.runNumber} · ${run.headBranch} · ${run.headSha.take(7)} · ${run.event}",
                    style = tabularStyle(MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (hasPat && !active && isFailure) {
                    KitPrimaryButton(
                        text = "Rerun failed",
                        icon = Icons.Rounded.Replay,
                        onClick = { onRerun(true) },
                    )
                }
                if (run.htmlUrl.startsWith("https://github.com/")) {
                    KitTonalButton(
                        text = "Open logs",
                        icon = Icons.Rounded.OpenInBrowser,
                        onClick = { onOpenUrl(run.htmlUrl) },
                    )
                }
                if (hasPat && active) {
                    KitTonalButton(
                        text = "Cancel",
                        icon = Icons.Rounded.Close,
                        accentColor = MaterialTheme.colorScheme.error,
                        onClick = onCancel,
                    )
                }
                if (hasPat && !active) {
                    KitQuietButton(
                        text = "Rerun all",
                        onClick = { onRerun(false) },
                    )
                }
                KitQuietButton(
                    text = if (loadingJobs) "Loading..." else "Refresh jobs",
                    enabled = !loadingJobs,
                    onClick = onLoadJobs,
                )
            }

            KitPanel(loading = loadingJobs) {
                when {
                    loadingJobs && jobs == null -> {
                        Text(
                            "Loading jobs and steps...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                    jobs.isNullOrEmpty() -> {
                        Text(
                            "No jobs reported for this run.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                    else -> {
                        jobs.forEachIndexed { idx, job ->
                            if (idx > 0) KitDivider()
                            val (jBg, jFg, jDot) = runStatusColors(job.status, job.conclusion)
                            val jobOutcome = formatRunOutcome(job.status, job.conclusion)
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        job.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        KitTag(label = jobOutcome, containerColor = jBg, contentColor = jFg, dotColor = jDot)
                                        if (job.htmlUrl.startsWith("https://github.com/")) {
                                            KitQuietButton(text = "Open", onClick = { onOpenUrl(job.htmlUrl) })
                                        }
                                    }
                                }
                                job.steps.forEach { step ->
                                    val stepOutcome = step.conclusion ?: step.status
                                    val stepFailed = step.conclusion == "failure" || step.conclusion == "timed_out"
                                    Text(
                                        "${step.number}. ${step.name} ($stepOutcome)",
                                        style = tabularStyle(MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)),
                                        color = if (stepFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkflowDispatchDialog(
    workflow: WorkflowDefinition,
    hasPat: Boolean,
    isLoadingSchema: Boolean,
    schemaError: String?,
    onDismiss: () -> Unit,
    onDispatch: (ref: String, inputs: Map<String, String>) -> Unit,
) {
    var refInput by remember(workflow.fileName) { mutableStateOf("main") }
    val values = remember(workflow.fileName, workflow.inputs) {
        mutableStateMapOf<String, String>().apply {
            workflow.inputs.forEach { put(it.key, it.defaultValue) }
        }
    }
    val missingRequired = workflow.inputs.any { it.required && values[it.key].orEmpty().isBlank() }
    val canConfirm = hasPat &&
        !isLoadingSchema &&
        schemaError.isNullOrBlank() &&
        workflow.supportsDispatch &&
        refInput.trim().isNotEmpty() &&
        !missingRequired

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(workflow.displayName, fontWeight = FontWeight.SemiBold) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    KitTag(
                        label = workflow.category,
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        workflow.fileName,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!hasPat) {
                    KitNoticeBanner(
                        message = "Read-only preview. Add a GitHub PAT in Settings to dispatch.",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (workflow.supportsDispatch && schemaError.isNullOrBlank() && !isLoadingSchema) {
                    OutlinedTextField(
                        value = refInput,
                        onValueChange = { refInput = it },
                        label = { Text("Branch / ref") },
                        singleLine = true,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                when {
                    isLoadingSchema -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Loading workflow_dispatch inputs...", style = MaterialTheme.typography.bodySmall)
                    }
                    !schemaError.isNullOrBlank() -> {
                        KitNoticeBanner(
                            message = schemaError,
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    !workflow.supportsDispatch -> {
                        KitNoticeBanner(
                            message = "This workflow does not accept manual workflow_dispatch runs.",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                    workflow.inputs.isEmpty() -> {
                        Text("This workflow takes no manual inputs.", style = MaterialTheme.typography.bodySmall)
                    }
                    else -> {
                        workflow.inputs.forEachIndexed { idx, spec ->
                            val cur = values[spec.key].orEmpty()
                            val label = if (spec.required) "${spec.key} *" else spec.key
                            when (spec.type) {
                                WorkflowInputType.BOOLEAN -> {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                            Text(label, style = MaterialTheme.typography.labelLarge)
                                            if (spec.description != spec.key) {
                                                Text(spec.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                        Switch(
                                            checked = cur.equals("true", ignoreCase = true),
                                            onCheckedChange = { checked -> values[spec.key] = if (checked) "true" else "false" },
                                        )
                                    }
                                }
                                WorkflowInputType.CHOICE -> {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(label, style = MaterialTheme.typography.labelLarge)
                                        if (spec.description != spec.key) {
                                            Text(spec.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                        if (spec.options.size > 4) {
                                            var expanded by remember { mutableStateOf(false) }
                                            Box(modifier = Modifier.fillMaxWidth()) {
                                                OutlinedButton(
                                                    onClick = { expanded = true },
                                                    shape = RoundedCornerShape(10.dp),
                                                    modifier = Modifier.fillMaxWidth(),
                                                ) {
                                                    Text(cur.ifBlank { "Select ${spec.key}" })
                                                }
                                                DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                                    spec.options.forEach { opt ->
                                                        DropdownMenuItem(
                                                            text = { Text(opt) },
                                                            onClick = {
                                                                values[spec.key] = opt
                                                                expanded = false
                                                            },
                                                        )
                                                    }
                                                }
                                            }
                                        } else {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp),
                                            ) {
                                                spec.options.forEach { opt ->
                                                    FilterChip(
                                                        selected = cur == opt,
                                                        onClick = { values[spec.key] = opt },
                                                        shape = RoundedCornerShape(10.dp),
                                                        label = { Text(opt) },
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                WorkflowInputType.STRING -> {
                                    OutlinedTextField(
                                        value = cur,
                                        onValueChange = { values[spec.key] = it },
                                        label = { Text(label) },
                                        supportingText = if (spec.description != spec.key) {
                                            { Text(spec.description) }
                                        } else null,
                                        singleLine = true,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            if (idx < workflow.inputs.lastIndex) {
                                KitDivider(insetStart = 0.dp, insetEnd = 0.dp)
                            }
                        }
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
        confirmButton = {
            Button(
                enabled = canConfirm,
                shape = RoundedCornerShape(10.dp),
                onClick = {
                    val payload = buildMap {
                        workflow.inputs.forEach { spec ->
                            val v = values[spec.key].orEmpty()
                            if (v.isNotEmpty() || spec.required || spec.type == WorkflowInputType.BOOLEAN) {
                                put(spec.key, v)
                            }
                        }
                    }
                    onDispatch(refInput.trim(), payload)
                },
            ) {
                Text("Dispatch workflow")
            }
        },
    )
}
