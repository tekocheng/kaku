package com.dev.bootkit.ui

import android.app.Application
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dev.bootkit.BuildConfig
import com.dev.bootkit.data.flash.FlashEngine
import com.dev.bootkit.data.model.AppChangelogEntry
import com.dev.bootkit.data.model.AppUpdateInfo
import com.dev.bootkit.data.model.BackupEntry
import com.dev.bootkit.data.model.BootImageInspection
import com.dev.bootkit.data.model.DeviceInfo
import com.dev.bootkit.data.model.FlashZipInspection
import com.dev.bootkit.data.model.ImageHeaderCheck
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.PushServiceType
import com.dev.bootkit.data.model.PushStatusSnapshot
import com.dev.bootkit.data.model.RebootTarget
import com.dev.bootkit.data.model.ReleaseAsset
import com.dev.bootkit.data.model.ReleaseViewItem
import com.dev.bootkit.data.model.SlotSnapshot
import com.dev.bootkit.data.model.ThemePreference
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.model.WorkflowDefinition
import com.dev.bootkit.data.model.WorkflowJobSummary
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.network.GitHubClient
import com.dev.bootkit.data.notify.PushManager
import com.dev.bootkit.data.notify.UpdateMonitorWorker
import com.dev.bootkit.data.notify.UpdateNotifier
import com.dev.bootkit.data.notify.WorkflowMonitorWorker
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.data.storage.BootkitStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TaskLogState(
    val title: String,
    val running: Boolean,
    val lines: List<String>,
    val exitCode: Int? = null,
    val offerReboot: Boolean = false,
)

sealed interface PendingConfirm {
    data class FlashAk3(
        val fileName: String,
        val filePath: String,
        val expectedSha256: String?,
        val inspection: FlashZipInspection?,
    ) : PendingConfirm

    data class FlashRawImage(
        val fileName: String,
        val filePath: String,
        val slotSuffix: String,
        val partition: String,
        val maxBytes: Long,
        val headerCheck: ImageHeaderCheck?,
    ) : PendingConfirm

    data class SwitchSlot(val targetSlot: String) : PendingConfirm
    data class Reboot(val target: RebootTarget) : PendingConfirm
    data class DeleteAsset(
        val assetId: Long,
        val assetName: String,
        val tagName: String,
        val repo: String,
    ) : PendingConfirm
    data class DeleteRelease(
        val releaseId: Long,
        val tagName: String,
        val repo: String,
    ) : PendingConfirm
    data class PromoteRelease(
        val releaseId: Long,
        val tagName: String,
        val repo: String,
        val fromDraft: Boolean,
        val supportsPromoteWorkflow: Boolean,
    ) : PendingConfirm
}

data class BootkitUiState(
    val selectedTab: Int = 0,
    val repo: String = BootkitStore.DEFAULT_REPO,
    val hasPat: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val dynamicColor: Boolean = true,
    val workflowNotifyMode: NotifyMode = NotifyMode.OFF,
    val updateChannel: UpdateChannel = UpdateChannel.STABLE,
    val updateNotifyMode: NotifyMode = NotifyMode.OFF,
    val pushStatus: PushStatusSnapshot = PushStatusSnapshot(),
    val pushSyncing: Boolean = false,

    val deviceLoading: Boolean = true,
    val device: DeviceInfo = DeviceInfo(),
    val slots: SlotSnapshot = SlotSnapshot(),
    val backups: List<BackupEntry> = emptyList(),
    val deviceError: String? = null,
    val inspectionDialog: BootImageInspection? = null,

    val releasesLoading: Boolean = false,
    val releases: List<ReleaseViewItem> = emptyList(),
    val releasesError: String? = null,
    val releaseSearch: String = "",
    val releaseSourceFilter: String = "All",
    val activeDownloadName: String? = null,
    val downloadProgress: Float = 0f,

    val actionsLoading: Boolean = false,
    val workflows: List<WorkflowDefinition> = emptyList(),
    val runs: List<WorkflowRunSummary> = emptyList(),
    val workflowsError: String? = null,
    val runsError: String? = null,
    val workflowCategoryFilter: String = "All",
    val jobsByRunId: Map<Long, List<WorkflowJobSummary>> = emptyMap(),
    val loadingJobsRunId: Long? = null,
    val dispatchDialogWorkflow: WorkflowDefinition? = null,
    val dispatchSchemaLoading: Boolean = false,
    val dispatchSchemaError: String? = null,

    val tokenStatus: String? = null,
    val tokenChecking: Boolean = false,
    val updateChecking: Boolean = false,
    val updateInfo: AppUpdateInfo? = null,
    val updateError: String? = null,
    val updateDownloading: Boolean = false,

    val changelogLoading: Boolean = false,
    val changelogEntries: List<AppChangelogEntry> = emptyList(),
    val changelogError: String? = null,

    val pendingConfirm: PendingConfirm? = null,
    val taskLog: TaskLogState? = null,
    val noticeMessage: String? = null,
)

class BootkitViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val store = BootkitStore(application)
    private val github = GitHubClient()

    private var activeRunPollJob: Job? = null
    private var updateCheckJob: Job? = null
    private var deviceRefreshJob: Job? = null
    private var releasesRefreshJob: Job? = null
    private var actionsRefreshJob: Job? = null
    private var changelogJob: Job? = null
    private var isForeground: Boolean = true
    private var releaseFilterUserSet: Boolean = false
    private var lastInspectedPickedFile: File? = null
    private var lastDeviceSyncMs: Long = 0L
    private var lastReleasesSyncMs: Long = 0L
    private var lastActionsSyncMs: Long = 0L
    private var lastUpdateCheckMs: Long = 0L
    private var lastChangelogSyncMs: Long = 0L

    private val _uiState = MutableStateFlow(
        BootkitUiState(
            repo = store.getTargetRepo(),
            hasPat = store.getGitHubPat().isNotBlank(),
            themePreference = store.getThemePreference(),
            dynamicColor = store.isDynamicColorEnabled(),
            workflowNotifyMode = store.getWorkflowNotifyMode(),
            updateChannel = store.getUpdateChannel(),
            updateNotifyMode = store.getUpdateNotifyMode(),
            pushStatus = PushManager.inspectStatus(application),
        ),
    )
    val uiState: StateFlow<BootkitUiState> = _uiState.asStateFlow()

    init {
        cleanupTransientCaches()
        WorkflowMonitorWorker.syncSchedule(app, _uiState.value.workflowNotifyMode)
        UpdateMonitorWorker.syncSchedule(app, _uiState.value.updateNotifyMode)
        viewModelScope.launch {
            PushManager.statusChanged.collect { refreshPushStatus() }
        }
        refreshDevice()
        if (_uiState.value.updateNotifyMode != NotifyMode.OFF) {
            checkAppUpdate(silent = true, notifyIfFound = true)
        }
    }

    fun setForeground(active: Boolean) {
        isForeground = active
        if (active) {
            refreshPushStatus()
            autoRefreshCurrentTab()
            if (_uiState.value.updateNotifyMode != NotifyMode.OFF &&
                updateCheckJob?.isActive != true &&
                isRefreshStale(lastUpdateCheckMs, nowMs(), UPDATE_REFRESH_TTL_MS)
            ) {
                checkAppUpdate(silent = true, notifyIfFound = true)
            }
        }
        syncForegroundPoll()
    }

    fun selectTab(index: Int) {
        _uiState.update { it.copy(selectedTab = index) }
        autoRefreshTab(index)
        if (index == 2) {
            syncForegroundPoll()
        } else {
            activeRunPollJob?.cancel()
            activeRunPollJob = null
        }
    }

    private fun autoRefreshCurrentTab() = autoRefreshTab(_uiState.value.selectedTab)

    private fun autoRefreshTab(index: Int) {
        val now = nowMs()
        when (index) {
            0 -> if (deviceRefreshJob?.isActive != true && isRefreshStale(lastDeviceSyncMs, now, DEVICE_REFRESH_TTL_MS)) {
                refreshDevice()
            }
            1 -> if (releasesRefreshJob?.isActive != true && isRefreshStale(lastReleasesSyncMs, now, GITHUB_REFRESH_TTL_MS)) {
                refreshReleases()
            }
            2 -> if (actionsRefreshJob?.isActive != true && isRefreshStale(lastActionsSyncMs, now, GITHUB_REFRESH_TTL_MS)) {
                refreshActions()
            }
        }
    }

    fun clearNotice() = _uiState.update { it.copy(noticeMessage = null) }
    fun notifyUser(message: String) = postNotice(message)
    fun dismissConfirm() {
        deleteTransientCacheFile(_uiState.value.pendingConfirm)
        _uiState.update { it.copy(pendingConfirm = null) }
    }

    fun dismissInspection() {
        lastInspectedPickedFile?.let { deleteIfTransientCache(it) }
        lastInspectedPickedFile = null
        _uiState.update { it.copy(inspectionDialog = null) }
    }
    fun dismissTaskLog() {
        if (_uiState.value.taskLog?.running == false) {
            _uiState.update { it.copy(taskLog = null) }
        }
    }

    fun refreshDevice() {
        if (deviceRefreshJob?.isActive == true) return
        deviceRefreshJob = viewModelScope.launch {
            _uiState.update { it.copy(deviceLoading = true, deviceError = null) }
            runCatching {
                val dev = FlashEngine.probeDevice()
                val slots = FlashEngine.probeSlotPartitions(dev.hasRoot, dev.activeSlot)
                val backups = if (dev.hasRoot) FlashEngine.listBackups(dev.codename) else emptyList()
                Triple(dev, slots, backups)
            }.onSuccess { (dev, slots, backups) ->
                lastDeviceSyncMs = nowMs()
                _uiState.update { cur ->
                    val autoFilter = if (!releaseFilterUserSet && dev.detectedRomSource.isNotBlank() &&
                        (cur.releases.isEmpty() || cur.releases.any { it.sourceLabel == dev.detectedRomSource })
                    ) {
                        dev.detectedRomSource
                    } else {
                        cur.releaseSourceFilter
                    }
                    cur.copy(
                        deviceLoading = false,
                        device = dev,
                        slots = slots,
                        backups = backups,
                        releaseSourceFilter = autoFilter,
                    )
                }
            }.onFailure { exc ->
                _uiState.update {
                    it.copy(deviceLoading = false, deviceError = exc.message ?: "Failed to probe device.")
                }
            }
        }
    }

    fun stagePickedZipForFlash(uri: Uri) {
        viewModelScope.launch {
            val (file, name) = copyUriToCache(uri, "picked-ak3.zip") ?: run {
                postNotice("Could not read selected ZIP file.")
                return@launch
            }
            val insp = FlashEngine.inspectZip(file, expectedSha256 = null)
            if (!insp.hasUpdateBinary) {
                file.delete()
                postNotice("Selected ZIP is not an AnyKernel3 installer (missing update-binary).")
                return@launch
            }
            _uiState.update {
                it.copy(
                    pendingConfirm = PendingConfirm.FlashAk3(
                        fileName = name,
                        filePath = file.absolutePath,
                        expectedSha256 = null,
                        inspection = insp,
                    ),
                )
            }
        }
    }

    fun stagePickedImageForInspect(uri: Uri) {
        viewModelScope.launch {
            val (file, name) = copyUriToCache(uri, "picked-inspect.img") ?: run {
                postNotice("Could not read selected image file.")
                return@launch
            }
            val info = FlashEngine.inspectBootImage(file, displayName = name)
            lastInspectedPickedFile?.let { if (it != file) deleteIfTransientCache(it) }
            lastInspectedPickedFile = file
            _uiState.update { it.copy(inspectionDialog = info) }
        }
    }

    fun preparePickedImageForFlash(uri: Uri, slotSuffix: String, partition: String) {
        viewModelScope.launch {
            val (file, name) = copyUriToCache(uri, "picked-part.img") ?: run {
                postNotice("Could not read selected image file.")
                return@launch
            }
            val check = FlashEngine.inspectPartitionImageHeader(file, partition)
            if (check.blocked) {
                file.delete()
                postNotice(check.summary)
                return@launch
            }
            val (effectiveSlot, maxBytes) = resolveRawTarget(slotSuffix, partition)
            _uiState.update {
                it.copy(
                    pendingConfirm = PendingConfirm.FlashRawImage(
                        fileName = name,
                        filePath = file.absolutePath,
                        slotSuffix = effectiveSlot,
                        partition = partition,
                        maxBytes = maxBytes,
                        headerCheck = check,
                    ),
                )
            }
        }
    }

    fun requestBackupRestore(entry: BackupEntry, targetSlot: String, partitionOverride: String = "") {
        if (entry.isZip) {
            _uiState.update {
                it.copy(
                    pendingConfirm = PendingConfirm.FlashAk3(
                        fileName = entry.name,
                        filePath = entry.path,
                        expectedSha256 = null,
                        inspection = null,
                    ),
                )
            }
        } else {
            val part = partitionOverride.ifBlank { entry.guessedPartition }
            if (part !in FlashEngine.ALLOWED_PARTITIONS) {
                postNotice("Could not detect partition for ${entry.name}. Select a target partition manually.")
                return
            }
            val (effectiveSlot, maxBytes) = resolveRawTarget(targetSlot, part)
            _uiState.update {
                it.copy(
                    pendingConfirm = PendingConfirm.FlashRawImage(
                        fileName = entry.name,
                        filePath = entry.path,
                        slotSuffix = effectiveSlot,
                        partition = part,
                        maxBytes = maxBytes,
                        headerCheck = null,
                    ),
                )
            }
        }
    }

    fun requestSlotSwitch(targetSlot: String) {
        _uiState.update { it.copy(pendingConfirm = PendingConfirm.SwitchSlot(targetSlot)) }
    }

    fun requestReboot(target: RebootTarget) {
        _uiState.update { it.copy(pendingConfirm = PendingConfirm.Reboot(target)) }
    }

    fun requestDeleteAsset(tagName: String, asset: ReleaseAsset) {
        _uiState.update {
            it.copy(
                pendingConfirm = PendingConfirm.DeleteAsset(
                    assetId = asset.id,
                    assetName = asset.name,
                    tagName = tagName,
                    repo = it.repo,
                ),
            )
        }
    }

    fun requestDeleteRelease(item: ReleaseViewItem) {
        _uiState.update {
            it.copy(
                pendingConfirm = PendingConfirm.DeleteRelease(
                    releaseId = item.release.id,
                    tagName = item.release.tagName,
                    repo = it.repo,
                ),
            )
        }
    }

    fun requestPromoteRelease(item: ReleaseViewItem) {
        _uiState.update { cur ->
            val hasPromoteWf = cur.workflows.any { it.fileName == PROMOTE_WORKFLOW_FILE } ||
                cur.repo.equals(BootkitStore.DEFAULT_REPO, ignoreCase = true)
            cur.copy(
                pendingConfirm = PendingConfirm.PromoteRelease(
                    releaseId = item.release.id,
                    tagName = item.release.tagName,
                    repo = cur.repo,
                    fromDraft = item.release.draft,
                    supportsPromoteWorkflow = hasPromoteWf,
                ),
            )
        }
    }

    fun updateReleaseDetails(
        item: ReleaseViewItem,
        newTitle: String,
        newCleanNotes: String,
        newPrerelease: Boolean,
    ) {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        val mergedBody = ReleaseParser.mergeNotesWithHiddenMarkers(item.release.body, newCleanNotes)
        viewModelScope.launch {
            _uiState.update { it.copy(releasesLoading = true) }
            runCatching {
                github.updateRelease(
                    repo = repo,
                    token = token,
                    releaseId = item.release.id,
                    tagName = item.release.tagName,
                    name = newTitle.trim(),
                    body = mergedBody,
                    prerelease = newPrerelease,
                )
            }.onSuccess { updated ->
                _uiState.update { cur ->
                    cur.copy(
                        releasesLoading = false,
                        releases = cur.releases.map { existing ->
                            if (existing.release.id == updated.id) ReleaseParser.toViewItem(updated) else existing
                        },
                    )
                }
                val label = updated.name?.ifBlank { updated.tagName } ?: updated.tagName
                postNotice("Updated $label.")
            }.onFailure { exc ->
                _uiState.update { it.copy(releasesLoading = false) }
                postNotice(exc.message ?: "Could not update release.")
            }
        }
    }

    fun executeBackup(slotSuffix: String, partitions: List<String>) {
        if (partitions.isEmpty()) {
            postNotice("Select at least one partition to back up.")
            return
        }
        val codename = _uiState.value.device.codename
        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
        val prefix = "${slotSuffix.trimStart('_').ifBlank { "common" }}-$stamp"
        runLoggedTask("Backing up ${partitions.joinToString(", ")}", offerReboot = false) { log ->
            val rc = FlashEngine.backupPartitions(codename, slotSuffix, partitions, prefix, log)
            refreshDevice()
            rc
        }
    }

    fun confirmPendingAction(
        secondaryOption: Boolean = false,
        useWorkflow: Boolean = false,
    ) {
        val action = _uiState.value.pendingConfirm ?: return
        _uiState.update { it.copy(pendingConfirm = null) }
        when (action) {
            is PendingConfirm.FlashAk3 -> {
                runLoggedTask("Flashing ${action.fileName}", offerReboot = true) { log ->
                    val rc = FlashEngine.flashAnyKernelZip(action.filePath, action.expectedSha256, log)
                    deleteIfTransientCache(File(action.filePath))
                    rc
                }
            }
            is PendingConfirm.FlashRawImage -> {
                val targetLabel = "${action.partition}${action.slotSuffix}"
                runLoggedTask("Flashing $targetLabel", offerReboot = true) { log ->
                    val rc = FlashEngine.flashPartitionImage(
                        slotSuffix = action.slotSuffix,
                        partition = action.partition,
                        imgFile = File(action.filePath),
                        expectedMaxBytes = action.maxBytes,
                        allowUnslottedFallback = action.slotSuffix.isEmpty(),
                        onLine = log,
                    )
                    deleteIfTransientCache(File(action.filePath))
                    rc
                }
            }
            is PendingConfirm.SwitchSlot -> {
                runLoggedTask("Switching active slot to ${action.targetSlot}", offerReboot = true) { log ->
                    val rc = FlashEngine.setActiveBootSlot(action.targetSlot, log)
                    refreshDevice()
                    rc
                }
            }
            is PendingConfirm.Reboot -> {
                viewModelScope.launch {
                    val rc = FlashEngine.rebootDevice(action.target)
                    if (rc != 0) postNotice("Reboot failed (exit $rc). Check root permission.")
                }
            }
            is PendingConfirm.DeleteAsset -> {
                val token = store.getGitHubPat()
                viewModelScope.launch {
                    runCatching { github.deleteReleaseAsset(action.repo, token, action.assetId) }
                        .onSuccess {
                            _uiState.update { cur ->
                                cur.copy(
                                    releases = cur.releases.map { item ->
                                        if (item.release.tagName != action.tagName) item
                                        else {
                                            val updatedRel = item.release.copy(
                                                assets = item.release.assets.filterNot { it.id == action.assetId },
                                            )
                                            ReleaseParser.toViewItem(updatedRel)
                                        }
                                    },
                                )
                            }
                            postNotice("Deleted ${action.assetName}.")
                        }
                        .onFailure { exc -> postNotice(exc.message ?: "Could not delete asset.") }
                }
            }
            is PendingConfirm.DeleteRelease -> {
                val token = store.getGitHubPat()
                viewModelScope.launch {
                    runCatching {
                        github.deleteRelease(action.repo, token, action.releaseId, action.tagName, secondaryOption)
                    }.onSuccess {
                        _uiState.update { cur ->
                            cur.copy(releases = cur.releases.filterNot { it.release.id == action.releaseId })
                        }
                        val suffix = if (secondaryOption) " and tag" else ""
                        postNotice("Deleted release ${action.tagName}$suffix.")
                    }.onFailure { exc -> postNotice(exc.message ?: "Could not delete release.") }
                }
            }
            is PendingConfirm.PromoteRelease -> {
                val token = store.getGitHubPat()
                if (useWorkflow && action.tagName.isNotBlank()) {
                    viewModelScope.launch {
                        runCatching {
                            github.dispatchWorkflow(
                                repo = action.repo,
                                token = token,
                                workflowFile = PROMOTE_WORKFLOW_FILE,
                                inputs = buildPromoteWorkflowInputs(action.tagName),
                            )
                        }.onSuccess {
                            if (_uiState.value.workflowNotifyMode == NotifyMode.ALWAYS) {
                                WorkflowMonitorWorker.scheduleFollowUp(app)
                            }
                            lastReleasesSyncMs = 0L
                            lastActionsSyncMs = 0L
                            postNotice("Dispatched $PROMOTE_WORKFLOW_FILE for ${action.tagName}.")
                            refreshActions()
                        }.onFailure { exc ->
                            postNotice(exc.message ?: "Could not dispatch $PROMOTE_WORKFLOW_FILE.")
                        }
                    }
                    return
                }
                val targetPrerelease = if (action.fromDraft) secondaryOption else false
                viewModelScope.launch {
                    _uiState.update { it.copy(releasesLoading = true) }
                    runCatching {
                        github.updateRelease(
                            repo = action.repo,
                            token = token,
                            releaseId = action.releaseId,
                            tagName = action.tagName,
                            draft = false,
                            prerelease = targetPrerelease,
                        )
                    }.onSuccess { updated ->
                        _uiState.update { cur ->
                            cur.copy(
                                releasesLoading = false,
                                releases = cur.releases.map { existing ->
                                    if (existing.release.id == updated.id) ReleaseParser.toViewItem(updated) else existing
                                },
                            )
                        }
                        val msg = when {
                            action.fromDraft && targetPrerelease -> "Published ${action.tagName} as pre-release."
                            action.fromDraft -> "Published ${action.tagName}."
                            else -> "Promoted ${action.tagName} to stable."
                        }
                        postNotice(msg)
                    }.onFailure { exc ->
                        _uiState.update { it.copy(releasesLoading = false) }
                        postNotice(exc.message ?: "Could not promote release.")
                    }
                }
            }
        }
    }

    private fun runLoggedTask(
        title: String,
        offerReboot: Boolean,
        block: suspend (onLine: (String) -> Unit) -> Int,
    ) {
        if (_uiState.value.taskLog?.running == true) {
            postNotice("Another root task is already running.")
            return
        }
        _uiState.update {
            it.copy(taskLog = TaskLogState(title = title, running = true, lines = emptyList()))
        }
        viewModelScope.launch {
            val rc = block { line ->
                _uiState.update { cur ->
                    val log = cur.taskLog ?: return@update cur
                    val nextLines = if (log.lines.size >= 400) log.lines.drop(1) + line else log.lines + line
                    cur.copy(taskLog = log.copy(lines = nextLines))
                }
            }
            _uiState.update { cur ->
                val log = cur.taskLog ?: return@update cur
                cur.copy(
                    taskLog = log.copy(
                        running = false,
                        exitCode = rc,
                        offerReboot = offerReboot && rc == 0,
                    ),
                )
            }
        }
    }

    fun setReleaseSearch(query: String) = _uiState.update { it.copy(releaseSearch = query) }
    fun setReleaseSourceFilter(source: String) {
        releaseFilterUserSet = true
        _uiState.update { it.copy(releaseSourceFilter = source) }
    }

    fun refreshReleases() {
        if (releasesRefreshJob?.isActive == true) return
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        releasesRefreshJob = viewModelScope.launch {
            _uiState.update { it.copy(releasesLoading = true, releasesError = null) }
            runCatching { github.fetchReleases(repo, token) }
                .onSuccess { list ->
                    lastReleasesSyncMs = nowMs()
                    _uiState.update { cur ->
                        val detected = cur.device.detectedRomSource
                        val nextFilter = when {
                            releaseFilterUserSet -> cur.releaseSourceFilter
                            detected.isNotBlank() && list.any { it.sourceLabel == detected } -> detected
                            else -> "All"
                        }
                        cur.copy(releasesLoading = false, releases = list, releaseSourceFilter = nextFilter)
                    }
                }
                .onFailure { exc ->
                    _uiState.update {
                        it.copy(releasesLoading = false, releasesError = exc.message ?: "Failed to load releases.")
                    }
                }
        }
    }

    fun downloadReleaseAsset(
        asset: ReleaseAsset,
        expectedSha256: String,
        flashAfter: Boolean,
        isDraftRelease: Boolean = false,
    ) {
        if (_uiState.value.activeDownloadName != null) return
        val repo = _uiState.value.repo
        val dir = downloadsCacheDir().apply { mkdirs() }
        val safeName = sanitizeFileName(asset.name, "release-asset.bin")
        val dest = File(dir, safeName)
        val token = store.getGitHubPat()
        // Draft release assets require the authenticated API asset URL instead of browser_download_url.
        val resolvedUrl = if (isDraftRelease && asset.id > 0L && token.isNotBlank()) {
            GitHubClient.buildRepoApiUrl(repo, listOf("releases", "assets", asset.id.toString()))
        } else {
            asset.downloadUrl
        }
        viewModelScope.launch {
            _uiState.update { it.copy(activeDownloadName = asset.name, downloadProgress = 0f) }
            runCatching {
                var lastPct = -1
                github.downloadFile(resolvedUrl, dest, token) { done, total ->
                    val pct = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    val pctInt = (pct * 100f).toInt()
                    if (pctInt != lastPct || pct == 1f) {
                        lastPct = pctInt
                        _uiState.update { it.copy(downloadProgress = pct) }
                    }
                }
            }.onSuccess { downloaded ->
                val expected = expectedSha256.trim().lowercase(Locale.US)
                val actual = FlashEngine.computeSha256(downloaded)
                if (expected.length == 64 && actual != expected) {
                    downloaded.delete()
                    _uiState.update { it.copy(activeDownloadName = null, downloadProgress = 0f) }
                    postNotice("SHA-256 mismatch for ${asset.name}. Download discarded.")
                    return@onSuccess
                }
                _uiState.update { it.copy(activeDownloadName = null, downloadProgress = 0f) }
                if (flashAfter && safeName.endsWith(".zip", ignoreCase = true)) {
                    val insp = FlashEngine.inspectZip(downloaded, expected.ifBlank { null })
                    if (!insp.hasUpdateBinary) {
                        downloaded.delete()
                        postNotice("Downloaded ${asset.name}, but it is not an AnyKernel3 ZIP.")
                        return@onSuccess
                    }
                    _uiState.update {
                        it.copy(
                            pendingConfirm = PendingConfirm.FlashAk3(
                                fileName = asset.name,
                                filePath = downloaded.absolutePath,
                                expectedSha256 = expected.ifBlank { null },
                                inspection = insp,
                            ),
                        )
                    }
                } else {
                    val savedLabel = try {
                        runCatching { saveToPublicDownloads(downloaded, safeName) }.getOrNull()
                    } finally {
                        downloaded.delete()
                    }
                    if (savedLabel != null) {
                        postNotice("Saved to $savedLabel (${actual.take(12)}...).")
                    } else {
                        postNotice("Could not export ${asset.name} to Downloads.")
                    }
                }
            }.onFailure { exc ->
                _uiState.update { it.copy(activeDownloadName = null, downloadProgress = 0f) }
                postNotice(exc.message ?: "Download failed.")
            }
        }
    }

    fun setWorkflowCategoryFilter(cat: String) = _uiState.update { it.copy(workflowCategoryFilter = cat) }

    fun setWorkflowNotifyMode(mode: NotifyMode) {
        store.setWorkflowNotifyMode(mode)
        WorkflowMonitorWorker.syncSchedule(app, mode)
        _uiState.update { it.copy(workflowNotifyMode = mode) }
        if (mode != NotifyMode.OFF && _uiState.value.runs.isNotEmpty()) {
            store.applyWorkflowTransitions(_uiState.value.repo, _uiState.value.runs)
        }
        syncForegroundPoll()
        postNotice("Workflow notifications: ${mode.label}.")
    }

    fun refreshActions() {
        if (actionsRefreshJob?.isActive == true) return
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        actionsRefreshJob = viewModelScope.launch {
            _uiState.update { it.copy(actionsLoading = true, workflowsError = null, runsError = null) }
            val (wfRes, runsRes) = coroutineScope {
                val wfDeferred = async { runCatching { github.fetchRepositoryWorkflows(repo, token) } }
                val runsDeferred = async { runCatching { github.fetchRecentWorkflowRuns(repo, token) } }
                wfDeferred.await() to runsDeferred.await()
            }
            if (wfRes.isSuccess && runsRes.isSuccess) {
                lastActionsSyncMs = nowMs()
            }
            runsRes.getOrNull()?.let { runs ->
                processRunTransitions(repo, runs)
            }
            _uiState.update { cur ->
                cur.copy(
                    actionsLoading = false,
                    workflows = wfRes.getOrDefault(cur.workflows),
                    workflowsError = wfRes.exceptionOrNull()?.message,
                    runs = runsRes.getOrDefault(cur.runs),
                    runsError = runsRes.exceptionOrNull()?.message,
                )
            }
            syncForegroundPoll()
        }
    }

    private fun processRunTransitions(repo: String, runs: List<WorkflowRunSummary>) {
        val mode = _uiState.value.workflowNotifyMode
        val finished = store.applyWorkflowTransitions(repo, runs)
        if (mode != NotifyMode.OFF && finished.isNotEmpty()) {
            WorkflowNotifier.notifyFinishedRuns(app, repo, finished)
        }
    }

    private fun syncForegroundPoll() {
        val s = _uiState.value
        val hasActive = s.runs.any { it.status == "queued" || it.status == "in_progress" || it.status == "waiting" }
        val shouldPoll = isForeground && s.selectedTab == 2 && hasActive
        if (!shouldPoll) {
            activeRunPollJob?.cancel()
            activeRunPollJob = null
            return
        }
        if (activeRunPollJob?.isActive == true) return
        activeRunPollJob = viewModelScope.launch {
            while (true) {
                delay(20_000L)
                val cur = _uiState.value
                if (!isForeground || cur.selectedTab != 2) break
                val runs = runCatching { github.fetchRecentWorkflowRuns(cur.repo, store.getGitHubPat()) }.getOrNull() ?: continue
                processRunTransitions(cur.repo, runs)
                _uiState.update { it.copy(runs = runs, runsError = null) }
                if (runs.none { it.status == "queued" || it.status == "in_progress" || it.status == "waiting" }) {
                    break
                }
            }
        }
    }

    override fun onCleared() {
        activeRunPollJob?.cancel()
        super.onCleared()
    }

    fun openWorkflowDispatch(wf: WorkflowDefinition) {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        _uiState.update {
            it.copy(dispatchDialogWorkflow = wf, dispatchSchemaLoading = true, dispatchSchemaError = null)
        }
        viewModelScope.launch {
            runCatching { github.fetchWorkflowSchema(repo, wf.fileName, token = token) }
                .onSuccess { schema ->
                    _uiState.update {
                        it.copy(
                            dispatchSchemaLoading = false,
                            dispatchDialogWorkflow = wf.copy(
                                displayName = schema.displayName.ifBlank { wf.displayName },
                                supportsDispatch = schema.supportsDispatch,
                                inputs = schema.inputs,
                            ),
                        )
                    }
                }
                .onFailure { exc ->
                    _uiState.update {
                        it.copy(dispatchSchemaLoading = false, dispatchSchemaError = exc.message ?: "Failed to read workflow schema.")
                    }
                }
        }
    }

    fun dismissDispatchDialog() = _uiState.update {
        it.copy(dispatchDialogWorkflow = null, dispatchSchemaLoading = false, dispatchSchemaError = null)
    }

    fun dispatchWorkflow(wf: WorkflowDefinition, inputs: Map<String, String>, ref: String = "main") {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        val cleanRef = ref.trim().ifBlank { "main" }
        viewModelScope.launch {
            runCatching { github.dispatchWorkflow(repo, token, wf.fileName, inputs, ref = cleanRef) }
                .onSuccess {
                    dismissDispatchDialog()
                    if (_uiState.value.workflowNotifyMode == NotifyMode.ALWAYS) {
                        WorkflowMonitorWorker.scheduleFollowUp(app)
                    }
                    postNotice("Dispatched ${wf.displayName}.")
                    refreshActions()
                }
                .onFailure { exc -> postNotice(exc.message ?: "Dispatch failed.") }
        }
    }

    fun loadJobsForRun(runId: Long) {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        viewModelScope.launch {
            _uiState.update { it.copy(loadingJobsRunId = runId) }
            runCatching { github.fetchWorkflowRunJobs(repo, token, runId) }
                .onSuccess { jobs ->
                    _uiState.update {
                        it.copy(loadingJobsRunId = null, jobsByRunId = it.jobsByRunId + (runId to jobs))
                    }
                }
                .onFailure { exc ->
                    _uiState.update { it.copy(loadingJobsRunId = null) }
                    postNotice(exc.message ?: "Could not load run jobs.")
                }
        }
    }

    fun cancelRun(runId: Long) {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        viewModelScope.launch {
            runCatching { github.cancelWorkflowRun(repo, token, runId) }
                .onSuccess {
                    postNotice("Requested cancel for run #$runId.")
                    refreshActions()
                }
                .onFailure { exc -> postNotice(exc.message ?: "Cancel failed.") }
        }
    }

    fun rerunRun(runId: Long, failedOnly: Boolean) {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        viewModelScope.launch {
            runCatching { github.rerunWorkflowRun(repo, token, runId, failedOnly) }
                .onSuccess {
                    postNotice("Requested rerun for run #$runId.")
                    refreshActions()
                }
                .onFailure { exc -> postNotice(exc.message ?: "Rerun failed.") }
        }
    }

    fun saveRepo(raw: String) {
        if (!store.setTargetRepo(raw)) {
            postNotice("Use owner/repo format (for example tekocheng/kernel-builder).")
            return
        }
        val clean = store.getTargetRepo()
        activeRunPollJob?.cancel()
        activeRunPollJob = null
        releasesRefreshJob?.cancel()
        releasesRefreshJob = null
        actionsRefreshJob?.cancel()
        actionsRefreshJob = null
        lastReleasesSyncMs = 0L
        lastActionsSyncMs = 0L
        _uiState.update {
            it.copy(
                repo = clean,
                releasesLoading = false,
                actionsLoading = false,
                releases = emptyList(),
                workflows = emptyList(),
                runs = emptyList(),
                jobsByRunId = emptyMap(),
                workflowCategoryFilter = "All",
                workflowsError = null,
                runsError = null,
            )
        }
        if (store.isPushRelayRegistered()) {
            viewModelScope.launch {
                PushManager.syncRegistration(app)
                refreshPushStatus()
            }
        }
        postNotice("Repository saved: $clean")
    }

    fun savePat(raw: String) {
        if (!store.setGitHubPat(raw)) {
            postNotice("Could not save token in Android Keystore.")
            return
        }
        val has = store.getGitHubPat().isNotBlank()
        lastReleasesSyncMs = 0L
        lastActionsSyncMs = 0L
        _uiState.update { it.copy(hasPat = has, tokenStatus = if (has) "Token saved in Keystore." else "Token cleared.") }
    }

    fun testSavedPat() {
        val repo = _uiState.value.repo
        val token = store.getGitHubPat()
        viewModelScope.launch {
            _uiState.update { it.copy(tokenChecking = true, tokenStatus = null) }
            runCatching { github.verifyToken(repo, token) }
                .onSuccess { msg -> _uiState.update { it.copy(tokenChecking = false, tokenStatus = msg) } }
                .onFailure { exc -> _uiState.update { it.copy(tokenChecking = false, tokenStatus = exc.message ?: "Token check failed.") } }
        }
    }

    fun setThemePreference(mode: ThemePreference) {
        store.setThemePreference(mode)
        _uiState.update { it.copy(themePreference = mode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        store.setDynamicColorEnabled(enabled)
        _uiState.update { it.copy(dynamicColor = enabled) }
    }

    fun setUpdateChannel(channel: UpdateChannel) {
        if (_uiState.value.updateChannel == channel) return
        store.setUpdateChannel(channel)
        updateCheckJob?.cancel()
        updateCheckJob = null
        _uiState.update { it.copy(updateChannel = channel, updateChecking = false, updateInfo = null, updateError = null) }
        if (store.isPushRelayRegistered()) {
            viewModelScope.launch {
                PushManager.syncRegistration(app)
                refreshPushStatus()
            }
        }
        postNotice("Update channel: ${channel.label}.")
    }

    fun refreshPushStatus() {
        _uiState.update { it.copy(pushStatus = PushManager.inspectStatus(app)) }
    }

    fun setPushServiceType(type: PushServiceType) {
        val prevDist = store.getUnifiedPushDistributor()
        store.setPushServiceType(type)
        store.setLastPushError("")
        val next = PushManager.inspectStatus(app)
        _uiState.update { it.copy(pushStatus = next) }
        if (next.resolvedType == PushServiceType.UNIFIED_PUSH && next.selectedUnifiedPushDistributor.isNotBlank() &&
            store.getUnifiedPushEndpoint().isBlank()
        ) {
            PushManager.requestUnifiedPushRegister(app, next.selectedUnifiedPushDistributor)
        } else if (next.resolvedType == PushServiceType.IN_APP && prevDist.isNotBlank() && store.getUnifiedPushEndpoint().isNotBlank()) {
            PushManager.requestUnifiedPushUnregister(app, prevDist)
        }
        syncPushRegistration(silent = true)
    }

    fun selectUnifiedPushDistributor(pkg: String) {
        val prev = store.getUnifiedPushDistributor()
        if (prev.isNotBlank() && prev != pkg) {
            PushManager.requestUnifiedPushUnregister(app, prev)
        }
        store.setUnifiedPushEndpoint("")
        store.setPushRelayRegistered(false)
        PushManager.requestUnifiedPushRegister(app, pkg)
        refreshPushStatus()
        postNotice("Requested UnifiedPush registration from $pkg.")
    }

    fun savePushRelayConfig(rawUrl: String, rawSecret: String) {
        if (!store.setPushRelayUrl(rawUrl)) {
            postNotice("Relay URL must be a valid https:// URL.")
            return
        }
        if (rawSecret.isNotBlank() && !store.setPushRelaySecret(rawSecret)) {
            postNotice("Could not save push relay secret in Android Keystore.")
            return
        }
        refreshPushStatus()
        syncPushRegistration(silent = false)
    }

    fun clearPushRelaySecret() {
        viewModelScope.launch {
            _uiState.update { it.copy(pushSyncing = true) }
            PushManager.unregisterAndClearRelaySecret(app)
            _uiState.update { it.copy(pushSyncing = false, pushStatus = PushManager.inspectStatus(app)) }
            postNotice("Unregistered device and cleared push relay secret.")
        }
    }

    fun syncPushRegistration(silent: Boolean = false) {
        if (_uiState.value.pushSyncing) return
        viewModelScope.launch {
            _uiState.update { it.copy(pushSyncing = true) }
            val result = PushManager.syncRegistration(app)
            _uiState.update {
                it.copy(
                    pushSyncing = false,
                    pushStatus = PushManager.inspectStatus(app),
                )
            }
            if (!silent) {
                result.onSuccess { postNotice(it) }
                    .onFailure { postNotice(it.message ?: "Push sync failed.") }
            }
        }
    }

    fun sendTestPush() {
        if (_uiState.value.pushSyncing) return
        if (!WorkflowNotifier.hasNotificationPermission(app)) {
            postNotice("Grant notification permission in Android settings first.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(pushSyncing = true) }
            val result = PushManager.sendTestPush(app)
            _uiState.update { it.copy(pushSyncing = false, pushStatus = PushManager.inspectStatus(app)) }
            result.onSuccess { postNotice(it) }
                .onFailure { postNotice(it.message ?: "Test push failed.") }
        }
    }

    fun setUpdateNotifyMode(mode: NotifyMode) {
        store.setUpdateNotifyMode(mode)
        UpdateMonitorWorker.syncSchedule(app, mode)
        _uiState.update { it.copy(updateNotifyMode = mode) }
        postNotice("Update notifications: ${mode.label}.")
        if (mode != NotifyMode.OFF) {
            checkAppUpdate(silent = true, notifyIfFound = true)
        }
    }

    fun checkAppUpdate(silent: Boolean = false, notifyIfFound: Boolean = false) {
        val channel = _uiState.value.updateChannel
        val token = store.getGitHubPat()
        updateCheckJob?.cancel()
        updateCheckJob = viewModelScope.launch {
            if (!silent) {
                _uiState.update { it.copy(updateChecking = true, updateError = null, updateInfo = null) }
            }
            runCatching {
                github.checkAppUpdate(
                    currentVersion = BuildConfig.VERSION_NAME,
                    currentVersionCode = BuildConfig.VERSION_CODE,
                    appRepo = BootkitStore.APP_UPDATE_REPO,
                    channel = channel,
                    token = token,
                )
            }.onSuccess { info ->
                lastUpdateCheckMs = nowMs()
                _uiState.update { it.copy(updateChecking = false, updateInfo = info, updateError = null) }
                if (notifyIfFound && _uiState.value.updateNotifyMode != NotifyMode.OFF) {
                    val lastKey = store.getLastNotifiedUpdateKey()
                    if (UpdateNotifier.shouldNotifyUpdate(channel, info, lastKey)) {
                        UpdateNotifier.notifyUpdateAvailable(app, channel, info)
                        store.setLastNotifiedUpdateKey(UpdateNotifier.notificationKey(channel, info))
                    }
                }
            }.onFailure { exc ->
                if (!silent) {
                    _uiState.update {
                        it.copy(updateChecking = false, updateError = exc.message ?: "Update check failed.")
                    }
                }
            }
        }
    }

    fun downloadAndInstallUpdate(info: AppUpdateInfo) {
        if (_uiState.value.updateDownloading) return
        if (info.expectedSha256.length != 64) {
            _uiState.update { it.copy(updateError = "Missing SHA-256 checksum for ${info.apkName}. Update aborted.") }
            return
        }
        if (!GitHubClient.isAllowedReleaseDownloadUrl(info.apkDownloadUrl, BootkitStore.APP_UPDATE_REPO)) {
            _uiState.update { it.copy(updateError = "Blocked unexpected update URL.") }
            return
        }
        val dir = updatesCacheDir().apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val apkFile = File(dir, sanitizeFileName(info.apkName, "Bootkit-update.apk"))
        viewModelScope.launch {
            _uiState.update { it.copy(updateDownloading = true, updateError = null) }
            runCatching {
                github.downloadFile(info.apkDownloadUrl, apkFile)
                val actual = FlashEngine.computeSha256(apkFile)
                if (!actual.equals(info.expectedSha256, ignoreCase = true)) {
                    apkFile.delete()
                    throw IOException("APK SHA-256 mismatch. Update aborted.")
                }
                apkFile
            }.onSuccess { verifiedApk ->
                _uiState.update { it.copy(updateDownloading = false) }
                launchApkInstaller(verifiedApk)
            }.onFailure { exc ->
                _uiState.update { it.copy(updateDownloading = false, updateError = exc.message ?: "Update failed.") }
            }
        }
    }

    private fun launchApkInstaller(apkFile: File) {
        if (!app.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(permIntent) }
            postNotice("Allow installing unknown apps for Bootkit, then tap Install update again.")
            return
        }
        val uri = FileProvider.getUriForFile(app, "${app.packageName}.fileprovider", apkFile)
        val installIntent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { app.startActivity(installIntent) }
            .onFailure { postNotice("Could not launch Android package installer.") }
    }

    private suspend fun copyUriToCache(uri: Uri, fallbackName: String): Pair<File, String>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val resolver = app.contentResolver
                val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }?.takeIf { it.isNotBlank() } ?: fallbackName
                val dir = File(app.cacheDir, "picked").apply { mkdirs() }
                val dest = File(dir, sanitizeFileName(displayName, fallbackName))
                resolver.openInputStream(uri)?.use { inp ->
                    dest.outputStream().use { out ->
                        val buf = ByteArray(65536)
                        var total = 0L
                        while (true) {
                            val n = inp.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > 512L * 1024L * 1024L) throw IOException("File exceeds 512 MiB limit.")
                            out.write(buf, 0, n)
                        }
                    }
                } ?: return@withContext null
                dest to displayName
            }.getOrNull()
        }

    // Prefer slotted partition when present; fall back to unslotted commonPartitions on A/B devices.
    private fun resolveRawTarget(slotSuffix: String, partition: String): Pair<String, Long> {
        val slots = _uiState.value.slots
        val slotted = slots.partitionsForSlot(slotSuffix)
            .firstOrNull { it.name.equals(partition, ignoreCase = true) }
        if (slotted != null) return slotSuffix to slotted.sizeBytes
        val common = slots.commonPartitions
            .firstOrNull { it.name.equals(partition, ignoreCase = true) }
        if (common != null) return "" to common.sizeBytes
        return slotSuffix to 0L
    }

    private fun pickedCacheDir(): File = File(app.cacheDir, "picked")
    private fun downloadsCacheDir(): File = File(app.cacheDir, "downloads")
    private fun updatesCacheDir(): File = File(app.cacheDir, "updates")

    private fun cleanupTransientCaches() {
        runCatching {
            pickedCacheDir().listFiles()?.forEach { it.delete() }
            updatesCacheDir().listFiles()?.forEach { it.delete() }
        }
    }

    private fun deleteIfTransientCache(file: File) {
        runCatching {
            val target = file.canonicalPath
            val pickedBase = "${pickedCacheDir().canonicalPath}${File.separator}"
            val downloadsBase = "${downloadsCacheDir().canonicalPath}${File.separator}"
            if (target.startsWith(pickedBase) || target.startsWith(downloadsBase)) file.delete()
        }
    }

    private fun deleteTransientCacheFile(pending: PendingConfirm?) {
        val path = when (pending) {
            is PendingConfirm.FlashAk3 -> pending.filePath
            is PendingConfirm.FlashRawImage -> pending.filePath
            else -> return
        }
        deleteIfTransientCache(File(path))
    }

    fun loadAppChangelog(force: Boolean = false) {
        if (changelogJob?.isActive == true) return
        val cur = _uiState.value
        if (!force && cur.changelogEntries.isNotEmpty() &&
            !isRefreshStale(lastChangelogSyncMs, nowMs(), GITHUB_REFRESH_TTL_MS)
        ) {
            return
        }
        val token = store.getGitHubPat()
        changelogJob = viewModelScope.launch {
            _uiState.update { it.copy(changelogLoading = true, changelogError = null) }
            runCatching { github.fetchAppChangelog(BootkitStore.APP_UPDATE_REPO, token) }
                .onSuccess { entries ->
                    lastChangelogSyncMs = nowMs()
                    _uiState.update {
                        it.copy(changelogLoading = false, changelogEntries = entries, changelogError = null)
                    }
                }
                .onFailure { exc ->
                    _uiState.update {
                        it.copy(
                            changelogLoading = false,
                            changelogError = exc.message ?: "Could not load changelog.",
                        )
                    }
                }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun saveToPublicDownloads(sourceFile: File, fileName: String): String =
        withContext(Dispatchers.IO) {
            val mime = when {
                fileName.endsWith(".zip", ignoreCase = true) -> "application/zip"
                else -> "application/octet-stream"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val resolver = app.contentResolver
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, mime)
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/Bootkit")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Could not create Downloads entry.")
                try {
                    resolver.openOutputStream(uri)?.use { out ->
                        sourceFile.inputStream().use { inp -> inp.copyTo(out, bufferSize = 65536) }
                        out.flush()
                    } ?: throw IOException("Could not open Downloads output stream.")
                    val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
                    resolver.update(uri, done, null, null)
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
                "Downloads/Bootkit/$fileName"
            } else {
                val publicDir = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "Bootkit",
                )
                val targetDir = if ((publicDir.exists() || publicDir.mkdirs()) && publicDir.canWrite()) {
                    publicDir
                } else {
                    File(app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: app.filesDir, "Bootkit").apply { mkdirs() }
                }
                val target = File(targetDir, fileName)
                sourceFile.inputStream().use { inp ->
                    target.outputStream().use { out ->
                        inp.copyTo(out, bufferSize = 65536)
                        out.flush()
                    }
                }
                target.absolutePath
            }
        }

    private fun nowMs(): Long = SystemClock.elapsedRealtime()

    private fun postNotice(msg: String) {
        _uiState.update { it.copy(noticeMessage = msg) }
    }

    companion object {
        const val PROMOTE_WORKFLOW_FILE = "promote-release.yml"
        const val DEVICE_REFRESH_TTL_MS = 30_000L
        const val GITHUB_REFRESH_TTL_MS = 90_000L
        const val UPDATE_REFRESH_TTL_MS = 15L * 60_000L

        fun buildPromoteWorkflowInputs(tagName: String): Map<String, String> = mapOf(
            "tag" to tagName.trim(),
            "send_public" to "true",
            "dry_run" to "false",
            "force" to "false",
        )

        fun isRefreshStale(lastSyncMs: Long, nowMs: Long, ttlMs: Long): Boolean =
            lastSyncMs <= 0L || (nowMs - lastSyncMs) >= ttlMs

        fun sanitizeFileName(raw: String, fallback: String = "file"): String {
            val cleaned = raw.trim()
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .replace(Regex("\\.{2,}"), "_")
                .trim('.', '_', '-')
            return cleaned.ifEmpty { fallback }.take(128)
        }
    }
}
