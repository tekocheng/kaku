package com.dev.bootkit.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class ThemePreference(val label: String) {
    SYSTEM("System"),
    LIGHT("Light"),
    DARK("Dark"),
}

enum class NotifyMode(val label: String) {
    OFF("Off"),
    FOREGROUND("Foreground"),
    ALWAYS("Always"),
}

enum class PushServiceType(val label: String, val description: String) {
    AUTO("Auto", "Prefer Google FCM when configured, then UnifiedPush, otherwise In-App polling."),
    GOOGLE_FCM("Google FCM", "Instant push via GMS / microG (needs Firebase config and push relay)."),
    UNIFIED_PUSH("UnifiedPush", "Instant push via an installed UnifiedPush distributor (for example ntfy)."),
    IN_APP("In-App (Polling)", "Local foreground and WorkManager polling with no push server."),
}

data class PushStatusSnapshot(
    val selectedType: PushServiceType = PushServiceType.AUTO,
    val resolvedType: PushServiceType = PushServiceType.IN_APP,
    val gmsAvailable: Boolean = false,
    val firebaseConfigured: Boolean = false,
    val unifiedPushDistributors: List<String> = emptyList(),
    val selectedUnifiedPushDistributor: String = "",
    val relayUrl: String = "",
    val hasRelaySecret: Boolean = false,
    val registeredTokenPreview: String = "",
    val relayRegistered: Boolean = false,
    val lastError: String = "",
)

enum class UpdateChannel(val label: String, val description: String) {
    STABLE("Stable", "Only tagged stable releases."),
    CI("CI", "Stable releases and CI pre-releases from main."),
}

enum class RebootTarget(val label: String, val shellCommand: String) {
    SYSTEM("System", "svc power reboot || reboot"),
    RECOVERY("Recovery", "svc power reboot recovery || reboot recovery"),
    BOOTLOADER("Bootloader", "svc power reboot bootloader || reboot bootloader"),
    FASTBOOTD("Fastbootd", "svc power reboot fastboot || reboot fastboot"),
}

data class DeviceInfo(
    val codename: String = "unknown",
    val model: String = "Android",
    val androidVersion: String = "unknown",
    val romDisplay: String = "",
    val detectedRomSource: String = "",
    val activeSlot: String = "none",
    val unameRelease: String = "",
    val hasRoot: Boolean = false,
    val rootLabel: String = "None",
    val selinux: String = "",
)

data class SlotPartitionInfo(
    val name: String,
    val blockPath: String,
    val sizeBytes: Long,
)

data class SlotBootStatus(
    val slot: String,
    val bootable: Boolean?,
    val successful: Boolean?,
    val activeForNextBoot: Boolean,
)

data class SlotSnapshot(
    val activeSlot: String = "none",
    val isAbDevice: Boolean = false,
    val slotAPartitions: List<SlotPartitionInfo> = emptyList(),
    val slotBPartitions: List<SlotPartitionInfo> = emptyList(),
    val commonPartitions: List<SlotPartitionInfo> = emptyList(),
    val bootctlAvailable: Boolean = false,
    val nextBootSlot: String = "",
    val slotAStatus: SlotBootStatus? = null,
    val slotBStatus: SlotBootStatus? = null,
) {
    fun partitionsForSlot(slot: String): List<SlotPartitionInfo> = when (slot) {
        "_a" -> slotAPartitions
        "_b" -> slotBPartitions
        else -> commonPartitions
    }

    fun statusForSlot(slot: String): SlotBootStatus? = when (slot) {
        "_a" -> slotAStatus
        "_b" -> slotBStatus
        else -> null
    }
}

data class BackupEntry(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val isZip: Boolean,
    val guessedPartition: String = "",
)

data class ImageHeaderCheck(
    val blocked: Boolean,
    val recognized: Boolean,
    val summary: String,
)

data class FlashZipInspection(
    val hasUpdateBinary: Boolean,
    val actualSha256: String,
    val shaVerified: Boolean?,
)

data class BootImageInspection(
    val ok: Boolean,
    val error: String = "",
    val fileName: String = "",
    val fileSizeBytes: Long = 0L,
    val sha256: String = "",
    val format: String = "",
    val magic: String = "",
    val headerVersion: Int? = null,
    val pageSize: Int? = null,
    val kernelSize: Long = 0L,
    val ramdiskSize: Long = 0L,
    val dtbSize: Long = 0L,
    val osVersion: String = "",
    val securityPatch: String = "",
    val cmdline: String = "",
    val kernelCompression: String = "",
    val kernelVersionBanner: String = "",
    val hasAvbFooter: Boolean = false,
    val avbFlags: Long? = null,
    val avbFlagsSummary: String = "",
    val detectedPatches: List<String> = emptyList(),
)

@Serializable
data class ReleaseAsset(
    val id: Long = 0L,
    val name: String = "",
    val size: Long = 0L,
    @SerialName("browser_download_url") val downloadUrl: String = "",
)

@Serializable
data class GitHubRelease(
    val id: Long = 0L,
    @SerialName("tag_name") val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("published_at") val publishedAt: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    val assets: List<ReleaseAsset> = emptyList(),
)

@Serializable
data class ReleaseAuditKmi(
    val status: String = "",
)

@Serializable
data class ReleaseAuditEntry(
    val key: String = "",
    @SerialName("zip_name") val zipName: String = "",
    val susfs: String = "",
    val nomount: String = "",
    val kmi: ReleaseAuditKmi? = null,
)

@Serializable
data class ReleaseAuditMarker(
    val device: String = "",
    val source: String = "",
    val entries: List<ReleaseAuditEntry> = emptyList(),
)

data class ReleaseViewItem(
    val release: GitHubRelease,
    val marker: ReleaseAuditMarker?,
    val sourceLabel: String,
    val managerLabel: String,
    val uname: String,
    val shaMap: Map<String, String>,
    val kmiStatus: String,
    val badges: List<String>,
    val cleanNotes: String,
    val publishedDate: String,
)

enum class WorkflowInputType { STRING, BOOLEAN, CHOICE }

data class WorkflowInputSpec(
    val key: String,
    val description: String,
    val type: WorkflowInputType,
    val required: Boolean,
    val defaultValue: String,
    val options: List<String> = emptyList(),
)

data class WorkflowDefinition(
    val fileName: String,
    val displayName: String,
    val category: String,
    val htmlUrl: String = "",
    val supportsDispatch: Boolean = true,
    val inputs: List<WorkflowInputSpec> = emptyList(),
)

@Serializable
data class GitHubWorkflowItem(
    val id: Long = 0L,
    val name: String = "",
    val path: String = "",
    val state: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
)

@Serializable
data class GitHubWorkflowsResponse(
    val workflows: List<GitHubWorkflowItem> = emptyList(),
)

@Serializable
data class WorkflowRunSummary(
    val id: Long = 0L,
    val name: String = "",
    @SerialName("display_title") val displayTitle: String = "",
    @SerialName("head_branch") val headBranch: String = "",
    @SerialName("head_sha") val headSha: String = "",
    @SerialName("run_number") val runNumber: Int = 0,
    val status: String = "",
    val conclusion: String? = null,
    val event: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    @SerialName("created_at") val createdAt: String = "",
    @SerialName("updated_at") val updatedAt: String = "",
)

@Serializable
data class WorkflowRunsResponse(
    @SerialName("workflow_runs") val workflowRuns: List<WorkflowRunSummary> = emptyList(),
)

@Serializable
data class WorkflowStepSummary(
    val name: String = "",
    val status: String = "",
    val conclusion: String? = null,
    val number: Int = 0,
)

@Serializable
data class WorkflowJobSummary(
    val id: Long = 0L,
    val name: String = "",
    val status: String = "",
    val conclusion: String? = null,
    @SerialName("html_url") val htmlUrl: String = "",
    val steps: List<WorkflowStepSummary> = emptyList(),
)

@Serializable
data class WorkflowJobsResponse(
    val jobs: List<WorkflowJobSummary> = emptyList(),
)

data class AppUpdateInfo(
    val currentVersion: String,
    val latestVersion: String,
    val isUpdateAvailable: Boolean,
    val releaseTitle: String,
    val releaseUrl: String,
    val apkName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String,
    val releaseNotes: String,
    val publishedDate: String,
    val isNewerTagWithoutApk: Boolean = false,
    val tagName: String = "",
    val isPrerelease: Boolean = false,
)

data class AppChangelogEntry(
    val tagName: String,
    val version: String,
    val title: String,
    val publishedDate: String,
    val isPrerelease: Boolean,
    val notes: String,
    val releaseUrl: String,
)
