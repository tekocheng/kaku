package com.dev.kaku.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dev.kaku.data.model.WorkflowDefinition
import com.dev.kaku.data.model.WorkflowInputType
import com.dev.kaku.data.model.WorkflowJobSummary
import com.dev.kaku.data.model.WorkflowRunSummary
import com.dev.kaku.data.parser.WorkflowSchemaParser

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
    vm: KakuViewModel,
) {
    val context = LocalContext.current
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
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                listOf("Runs (${state.runs.size})", "Workflows (${state.workflows.size})").forEachIndexed { idx, label ->
                    SegmentedButton(
                        selected = section == idx,
                        onClick = { section = idx },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = 2),
                    ) {
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (!state.hasPat) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        "Read-only mode. Add a GitHub PAT in Settings to trigger, cancel, or rerun.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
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
                            label = { Text(cat) },
                        )
                    }
                }
            }
        }

        // Overlay progress on the divider so the LazyColumn below never relayouts while sliding.
        Box(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AnimatedVisibility(
                visible = state.actionsLoading,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(120)),
            ) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }

        AnimatedContent(
            targetState = section,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 5 * dir } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180, easing = FastOutSlowInEasing)) { -it / 5 * dir } + fadeOut(tween(140)))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "actionsSection",
        ) { activeSection ->
            if (activeSection == 0) {
                when {
                    !state.runsError.isNullOrBlank() -> {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Could not load recent runs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                            Text(state.runsError, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = vm::refreshActions) { Text("Retry runs") }
                        }
                    }
                    !state.actionsLoading && state.runs.isEmpty() -> {
                        Text(
                            "No workflow runs returned yet for ${state.repo}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(state.runs, key = { it.id }) { run ->
                                RunRow(
                                    run = run,
                                    onClick = { selectedRunId = run.id },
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
            } else {
                when {
                    !state.workflowsError.isNullOrBlank() -> {
                        Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Could not load workflows", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                            Text(state.workflowsError, style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(onClick = vm::refreshActions) { Text("Retry workflows") }
                        }
                    }
                    !state.actionsLoading && filteredWorkflows.isEmpty() -> {
                        Text(
                            "No active workflows found for this filter.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(20.dp),
                        )
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(filteredWorkflows, key = { it.fileName }) { wf ->
                                WorkflowRow(
                                    wf = wf,
                                    hasPat = state.hasPat,
                                    onOpenDispatch = { vm.openWorkflowDispatch(wf) },
                                    onOpenUrl = openUrl,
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
private fun RunRow(
    run: WorkflowRunSummary,
    onClick: () -> Unit,
) {
    val active = run.status == "queued" || run.status == "in_progress" || run.status == "waiting"
    val isFailure = run.conclusion == "failure" || run.conclusion == "timed_out" || run.conclusion == "cancelled"
    val dotColor = when {
        active -> MaterialTheme.colorScheme.primary
        isFailure -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    val outcome = if (run.conclusion.isNullOrBlank()) run.status else run.conclusion

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .background(dotColor, CircleShape),
        )
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = run.displayTitle.ifBlank { run.name },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "#${run.runNumber} · ${run.headBranch} · ${run.headSha.take(7)} · ${run.event}",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = outcome,
            style = MaterialTheme.typography.labelSmall,
            color = if (isFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun WorkflowRow(
    wf: WorkflowDefinition,
    hasPat: Boolean,
    onOpenDispatch: () -> Unit,
    onOpenUrl: (String) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDispatch)
            .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(
                wf.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${wf.fileName} · ${wf.category}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (wf.htmlUrl.startsWith("https://github.com/")) {
                IconButton(onClick = { onOpenUrl(wf.htmlUrl) }) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInBrowser,
                        contentDescription = "Open ${wf.displayName} on GitHub",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(onClick = onOpenDispatch) {
                Text(if (hasPat) "Run" else "Inspect")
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
    LaunchedEffect(run.id) {
        if (jobs == null && !loadingJobs) onLoadJobs()
    }
    val active = run.status == "queued" || run.status == "in_progress" || run.status == "waiting"
    val isFailure = run.conclusion == "failure" || run.conclusion == "timed_out" || run.conclusion == "cancelled"
    val outcomeLabel = if (run.conclusion.isNullOrBlank()) run.status else "${run.status} / ${run.conclusion}"

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(run.displayTitle.ifBlank { run.name }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    outcomeLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
                Text(
                    "#${run.runNumber} · ${run.headBranch} · ${run.headSha.take(7)} · ${run.event}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (run.htmlUrl.startsWith("https://github.com/")) {
                    OutlinedButton(onClick = { onOpenUrl(run.htmlUrl) }) { Text("Open logs") }
                }
                if (hasPat && active) {
                    TextButton(onClick = onCancel) { Text("Cancel") }
                }
                if (hasPat && !active) {
                    if (isFailure) {
                        Button(onClick = { onRerun(true) }) { Text("Rerun failed") }
                    }
                    TextButton(onClick = { onRerun(false) }) { Text("Rerun all") }
                }
                TextButton(onClick = onLoadJobs, enabled = !loadingJobs) {
                    Text(if (loadingJobs) "Loading..." else "Refresh jobs")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            when {
                loadingJobs && jobs == null -> {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text("Loading jobs and steps...", style = MaterialTheme.typography.bodySmall)
                }
                jobs.isNullOrEmpty() -> {
                    Text("No jobs reported for this run.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> {
                    jobs.forEachIndexed { idx, job ->
                        if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        val jobOutcome = job.conclusion ?: job.status
                        val jobFailed = job.conclusion == "failure" || job.conclusion == "timed_out"
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    "${job.name} · $jobOutcome",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (jobFailed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                )
                                if (job.htmlUrl.startsWith("https://github.com/")) {
                                    TextButton(onClick = { onOpenUrl(job.htmlUrl) }) { Text("Job") }
                                }
                            }
                            job.steps.forEach { step ->
                                val stepOutcome = step.conclusion ?: step.status
                                val stepFailed = step.conclusion == "failure" || step.conclusion == "timed_out"
                                Text(
                                    "${step.number}. ${step.name} ($stepOutcome)",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkflowDispatchDialog(
    workflow: WorkflowDefinition,
    isLoadingSchema: Boolean,
    schemaError: String?,
    onDismiss: () -> Unit,
    onDispatch: (Map<String, String>) -> Unit,
) {
    val values = remember(workflow.fileName, workflow.inputs) {
        mutableStateMapOf<String, String>().apply {
            workflow.inputs.forEach { put(it.key, it.defaultValue) }
        }
    }
    val missingRequired = workflow.inputs.any { it.required && values[it.key].orEmpty().isBlank() }
    val canConfirm = !isLoadingSchema && schemaError.isNullOrBlank() && workflow.supportsDispatch && !missingRequired

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(workflow.displayName) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "${workflow.fileName} · ${workflow.category}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when {
                    isLoadingSchema -> {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Loading workflow_dispatch inputs...", style = MaterialTheme.typography.bodySmall)
                    }
                    !schemaError.isNullOrBlank() -> {
                        Text(schemaError, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    !workflow.supportsDispatch -> {
                        Text(
                            "This workflow does not accept manual workflow_dispatch runs.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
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
                                            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                                spec.options.forEach { opt ->
                                                    FilterChip(
                                                        selected = cur == opt,
                                                        onClick = { values[spec.key] = opt },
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
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                            if (idx < workflow.inputs.lastIndex) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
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
                onClick = {
                    val payload = buildMap {
                        workflow.inputs.forEach { spec ->
                            val v = values[spec.key].orEmpty()
                            if (v.isNotEmpty() || spec.required || spec.type == WorkflowInputType.BOOLEAN) {
                                put(spec.key, v)
                            }
                        }
                    }
                    onDispatch(payload)
                },
            ) {
                Text("Dispatch workflow")
            }
        },
    )
}
