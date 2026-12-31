package com.dev.kaku.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import com.dev.kaku.data.model.WorkflowDefinition
import com.dev.kaku.data.model.WorkflowInputType
import com.dev.kaku.data.model.WorkflowJobSummary
import com.dev.kaku.data.model.WorkflowRunSummary
import com.dev.kaku.data.parser.WorkflowSchemaParser

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActionsTab(
    state: KakuUiState,
    vm: KakuViewModel,
) {
    val context = LocalContext.current
    val openUrl: (String) -> Unit = { raw ->
        if (raw.startsWith("https://github.com/")) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(raw))) }
        }
    }
    val categories = remember(state.workflows) {
        val present = state.workflows.map { it.category }.toSet()
        listOf("All") + WorkflowSchemaParser.WORKFLOW_CATEGORIES.drop(1).filter { it in present }
    }
    val filteredWorkflows = remember(state.workflows, state.workflowCategoryFilter) {
        if (state.workflowCategoryFilter == "All") state.workflows
        else state.workflows.filter { it.category == state.workflowCategoryFilter }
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
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!state.hasPat) {
                    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text("Read-only mode", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Add a fine-grained GitHub PAT (Actions: Read & write, Contents: Read) in Settings to dispatch, cancel, or rerun workflows.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                if (state.actionsLoading) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "Loading workflows and recent runs from ${state.repo}...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        item {
            OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Workflows (${filteredWorkflows.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    state.workflowsError?.let { err ->
                        Text(err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = vm::refreshActions) { Text("Retry workflows") }
                    }
                    if (state.workflows.isNotEmpty()) {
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
                        filteredWorkflows.forEachIndexed { idx, wf ->
                            if (idx > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(wf.displayName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${wf.fileName} | ${wf.category}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    if (wf.htmlUrl.startsWith("https://github.com/")) {
                                        TextButton(onClick = { openUrl(wf.htmlUrl) }) {
                                            Text("Open")
                                        }
                                    }
                                    TextButton(onClick = { vm.openWorkflowDispatch(wf) }) {
                                        Text(if (state.hasPat) "Run" else "Inspect")
                                    }
                                }
                            }
                        }
                    } else if (!state.actionsLoading && state.workflowsError == null) {
                        Text(
                            "No active workflows found for ${state.repo}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        item {
            Text(
                "Recent runs (${state.runs.size})",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        state.runsError?.let { err ->
            item {
                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Could not load recent runs", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        Text(err, style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = vm::refreshActions) { Text("Retry runs") }
                    }
                }
            }
        }

        if (!state.actionsLoading && state.runsError == null && state.runs.isEmpty()) {
            item {
                Text(
                    "No workflow runs returned yet for ${state.repo}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            items(state.runs, key = { it.id }) { run ->
                RunCard(
                    run = run,
                    hasPat = state.hasPat,
                    jobs = state.jobsByRunId[run.id],
                    loadingJobs = state.loadingJobsRunId == run.id,
                    onLoadJobs = { vm.loadJobsForRun(run.id) },
                    onOpenUrl = openUrl,
                    onCancel = { vm.cancelRun(run.id) },
                    onRerun = { failedOnly -> vm.rerunRun(run.id, failedOnly) },
                )
            }
        }

        item { Spacer(Modifier.padding(bottom = 12.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RunCard(
    run: WorkflowRunSummary,
    hasPat: Boolean,
    jobs: List<WorkflowJobSummary>?,
    loadingJobs: Boolean,
    onLoadJobs: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onCancel: () -> Unit,
    onRerun: (Boolean) -> Unit,
) {
    val active = run.status == "queued" || run.status == "in_progress" || run.status == "waiting"
    val outcomeLabel = if (run.conclusion.isNullOrBlank()) run.status else "${run.status} / ${run.conclusion}"
    val isFailure = run.conclusion == "failure" || run.conclusion == "timed_out" || run.conclusion == "cancelled"

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(run.displayTitle.ifBlank { run.name }, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
            Text(
                text = outcomeLabel,
                style = MaterialTheme.typography.labelLarge,
                color = if (isFailure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "#${run.runNumber} | ${run.headBranch} | ${run.headSha.take(7)} | ${run.event}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onLoadJobs, enabled = !loadingJobs) {
                    Text(if (loadingJobs) "Loading..." else if (jobs == null) "View jobs" else "Refresh jobs")
                }
                if (run.htmlUrl.startsWith("https://github.com/")) {
                    TextButton(onClick = { onOpenUrl(run.htmlUrl) }) { Text("Open logs") }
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
            }

            jobs?.let { list ->
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                if (list.isEmpty()) {
                    Text("No jobs reported for this run.", style = MaterialTheme.typography.bodySmall)
                } else {
                    list.forEachIndexed { idx, job ->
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
                                    "${job.name}: $jobOutcome",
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
                    "${workflow.fileName} | ${workflow.category}",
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
