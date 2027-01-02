package com.dev.bootkit

import com.dev.bootkit.data.flash.FlashEngine
import com.dev.bootkit.data.flash.RootShell
import com.dev.bootkit.data.model.GitHubRelease
import com.dev.bootkit.data.model.GitHubWorkflowsResponse
import com.dev.bootkit.data.model.NotifyMode
import com.dev.bootkit.data.model.PushServiceType
import com.dev.bootkit.data.model.ReleaseAsset
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.model.WorkflowInputType
import com.dev.bootkit.data.model.WorkflowJobsResponse
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.model.WorkflowRunsResponse
import com.dev.bootkit.data.network.GitHubClient
import com.dev.bootkit.data.network.BootkitHttp
import com.dev.bootkit.data.notify.PushManager
import com.dev.bootkit.data.notify.UpdateNotifier
import com.dev.bootkit.data.notify.WorkflowNotifier
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.data.parser.WorkflowSchemaParser
import com.dev.bootkit.ui.BootkitViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BootkitCoreTest {
    @Test
    fun workflowSchemaParserHandlesInputsAndQuotes() {
        val yaml = """
            name: Build Kernel AOSPA
            on:
              workflow_dispatch:
                inputs:
                  device:
                    description: "Target device" # trailing comment
                    required: true
                    type: choice
                    options:
                      - marble
                      - mondrian
                    default: marble
                  draft_release:
                    description: 'Draft release'
                    type: boolean
                    default: true
                  custom_name:
                    description: Optional label
                    type: string
                    default: ""
        """.trimIndent()
        val parsed = WorkflowSchemaParser.parseWorkflowDispatch(yaml)
        assertEquals("Build Kernel AOSPA", parsed.displayName)
        assertTrue(parsed.supportsDispatch)
        assertEquals(3, parsed.inputs.size)
        assertEquals(WorkflowInputType.CHOICE, parsed.inputs[0].type)
        assertEquals(listOf("marble", "mondrian"), parsed.inputs[0].options)
        assertEquals("Target device", parsed.inputs[0].description)
        assertEquals(WorkflowInputType.BOOLEAN, parsed.inputs[1].type)
        assertEquals("true", parsed.inputs[1].defaultValue)
        assertEquals(WorkflowInputType.STRING, parsed.inputs[2].type)
    }

    @Test
    fun bootkitHttpStripsAuthAcrossOriginsAndRejectsHttp() {
        val api = URI("https://api.github.com/repos/tekocheng/kernel-builder")
        val sameOrigin = URI("https://api.github.com/other")
        val azure = URI("https://results.actions.githubusercontent.com/blob")
        val diffPort = URI("https://api.github.com:8443/other")
        assertFalse(BootkitHttp.shouldStripAuthOnRedirect(api, sameOrigin))
        assertTrue(BootkitHttp.shouldStripAuthOnRedirect(api, azure))
        assertTrue(BootkitHttp.shouldStripAuthOnRedirect(api, diffPort))

        var rejected = false
        try {
            BootkitHttp.parseHttpsUri("http://example.com/file.zip")
        } catch (_: IOException) {
            rejected = true
        }
        assertTrue(rejected)
    }

    @Test
    fun gitHubClientValidatesSlugsAndSanitizesPat() {
        assertTrue(GitHubClient.isValidRepoSlug("tekocheng/kernel-builder"))
        assertFalse(GitHubClient.isValidRepoSlug("../evil"))
        assertFalse(GitHubClient.isValidRepoSlug("tekocheng/.."))
        assertTrue(GitHubClient.isValidWorkflowFile("build-aospa.yml"))
        assertFalse(GitHubClient.isValidWorkflowFile("../secret.yml"))
        assertEquals("ghp_abc123", GitHubClient.sanitizePat("  Bearer ghp_abc123\r\n"))
    }

    @Test
    fun releaseParserExtractsUnameShaAndSource() {
        val rel = GitHubRelease(
            id = 1L,
            tagName = "marble-aospa-r58",
            name = "AOSPA marble r58",
            body = """
                <!-- release-audit:{"device":"marble","source":"aospa-shadedark","entries":[{"key":"aospa-shadedark/kernelsu-next","zip_name":"KSU-Next.zip","susfs":"y","kmi":{"status":"ok"}}]} -->
                | Kernel `uname` | `5.10.226-calcite-698847589bf0` |
                ### `KSU-Next.zip`
                | ZIP & SHA-256 | `KSU-Next.zip` · `${"a".repeat(64)}` |
            """.trimIndent(),
            assets = listOf(ReleaseAsset(id = 10L, name = "KSU-Next.zip", size = 20_000_000L)),
        )
        val item = ReleaseParser.toViewItem(rel)
        assertEquals("AOSPA", item.sourceLabel)
        assertEquals("KernelSU-Next", item.managerLabel)
        assertEquals("5.10.226-calcite-698847589bf0", item.uname)
        assertEquals("a".repeat(64), item.shaMap["KSU-Next.zip"])
        assertTrue("SUSFS" in item.badges)
        assertTrue("KMI OK" in item.badges)
    }

    @Test
    fun imageHeaderInspectorBlocksArchivesAndMismatches() {
        val zipHdr = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0, 0, 0, 0)
        assertTrue(FlashEngine.inspectPartitionImageHeaderBytes(zipHdr, "boot").blocked)

        val bootHdr = "ANDROID!".toByteArray(Charsets.US_ASCII)
        assertFalse(FlashEngine.inspectPartitionImageHeaderBytes(bootHdr, "boot").blocked)
        assertTrue(FlashEngine.inspectPartitionImageHeaderBytes(bootHdr, "dtbo").blocked)
        assertTrue(FlashEngine.inspectPartitionImageHeaderBytes(bootHdr, "vbmeta").blocked)

        val vndrHdr = "VNDRBOOT".toByteArray(Charsets.US_ASCII)
        assertFalse(FlashEngine.inspectPartitionImageHeaderBytes(vndrHdr, "vendor_boot").blocked)
        assertTrue(FlashEngine.inspectPartitionImageHeaderBytes(vndrHdr, "boot").blocked)

        val avbHdr = "AVB0\u0000\u0000\u0000\u0000".toByteArray(Charsets.US_ASCII)
        assertFalse(FlashEngine.inspectPartitionImageHeaderBytes(avbHdr, "vbmeta").blocked)
        assertTrue(FlashEngine.inspectPartitionImageHeaderBytes(avbHdr, "boot").blocked)
    }

    @Test
    fun slotParserAndFlashScriptsEnforceSafetyGuards() {
        val snap = FlashEngine.parseSlotPartitions(
            lines = listOf(
                "PART|_a|boot|/dev/block/by-name/boot_a|134217728|1",
                "PART|_b|boot|/dev/block/by-name/boot_b|134217728|1",
                "BOOTCTL|1|_a",
                "SLOT_META|_a|1|1|1",
                "SLOT_META|_b|1|0|0",
            ),
            activeSlot = "_a",
        )
        assertTrue(snap.isAbDevice)
        assertTrue(snap.bootctlAvailable)
        assertEquals("_a", snap.nextBootSlot)
        assertEquals(1, snap.slotAPartitions.size)
        assertNull(FlashEngine.buildSetActiveBootSlotScript("invalid"))
        assertNotNull(FlashEngine.buildSetActiveBootSlotScript("_b"))

        val sha = "b".repeat(64)
        val ak3 = FlashEngine.buildAnyKernelFlashScript("/sdcard/a'b.zip", sha)
        assertTrue(ak3.contains(FlashEngine.STAGING_ROOT))
        assertTrue(ak3.contains("rmdir \"\$STAGING_ROOT\" \"/data/adb/bootkit\""))
        assertTrue(ak3.contains("rmdir \"/data/adb/kaku/tmp\" \"/data/adb/kaku\""))
        assertTrue(ak3.contains("sh \"\$BIN\" 3 3 \"\$TARGET_ZIP\" 3>&1 2>&1"))
        assertTrue(ak3.contains(RootShell.shellQuote("/sdcard/a'b.zip")))
        assertTrue(ak3.contains("EXPECTED_SHA=${RootShell.shellQuote(sha)}"))

        val partScript = FlashEngine.buildFlashPartitionScript("_a", "boot", "/sdcard/boot.img", 1024L, sha)
        assertTrue(partScript.contains("Verifying flashed bytes via SHA-256 read-back..."))
        assertTrue(partScript.contains("Zero-filling trailing partition bytes..."))
        assertTrue(partScript.contains("cut -d ' ' -f 1"))
        assertFalse(partScript.contains("awk "))
        assertTrue(partScript.contains(FlashEngine.STAGING_ROOT))
        assertTrue(partScript.contains("rmdir \"\$STAGING_ROOT\" \"/data/adb/bootkit\""))
        assertTrue(partScript.contains("rmdir \"/data/adb/kaku/tmp\" \"/data/adb/kaku\""))

        val unslottedScript = FlashEngine.buildFlashPartitionScript("", "dtbo", "/sdcard/dtbo.img", 1024L, sha)
        assertTrue(unslottedScript.contains("for candidate in \"\$PART_BASE\"; do"))
    }

    @Test
    fun sha256SumsAndSemverCompareWork() {
        val sha = "c".repeat(64)
        val sums = "$sha  Bootkit-v1.0.1.apk\n"
        assertEquals(sha, WorkflowSchemaParser.parseSha256Sums(sums, "Bootkit-v1.0.1.apk"))
        assertEquals("", WorkflowSchemaParser.parseSha256Sums(sums, "Other.apk"))
        assertTrue(ReleaseParser.compareSemver("1.0.0", "1.0.1") < 0)
        assertEquals(0, ReleaseParser.compareSemver("v1.2.0", "1.2.0"))
        assertTrue(ReleaseParser.compareSemver("1.0.1-ci.1.abc1234", "1.0.1-ci.2.def5678") < 0)
        assertTrue(ReleaseParser.compareSemver("1.0.1-ci.9.abc1234", "1.0.1") < 0)
        assertTrue(ReleaseParser.compareSemver("1.0.1", "1.0.2-ci.1.abc1234") < 0)
    }

    @Test
    fun updateSelectionAndNotifierHonorChannelAndDedup() {
        val repo = "tekocheng/bootkit"
        val stable = GitHubRelease(
            id = 1L,
            tagName = "v1.0.0",
            body = "<!-- version-code:1 -->",
            prerelease = false,
            assets = listOf(ReleaseAsset(id = 11L, name = "Bootkit-v1.0.0.apk", size = 100L, downloadUrl = "https://github.com/$repo/releases/download/v1.0.0/Bootkit-v1.0.0.apk")),
        )
        val ci1 = GitHubRelease(
            id = 2L,
            tagName = "v1.0.1-ci.1.aaaaaaa",
            body = "<!-- version-code:2 -->",
            prerelease = true,
            assets = listOf(ReleaseAsset(id = 12L, name = "Bootkit-v1.0.1-ci.1.aaaaaaa.apk", size = 100L, downloadUrl = "https://github.com/$repo/releases/download/v1.0.1-ci.1.aaaaaaa/Bootkit-v1.0.1-ci.1.aaaaaaa.apk")),
        )
        val ci2 = GitHubRelease(
            id = 3L,
            tagName = "v1.0.1-ci.2.bbbbbbb",
            body = "<!-- version-code:3 -->",
            prerelease = true,
            assets = listOf(ReleaseAsset(id = 13L, name = "Bootkit-v1.0.1-ci.2.bbbbbbb.apk", size = 100L, downloadUrl = "https://github.com/$repo/releases/download/v1.0.1-ci.2.bbbbbbb/Bootkit-v1.0.1-ci.2.bbbbbbb.apk")),
        )
        val releases = listOf(stable, ci1, ci2)

        val onStable = GitHubClient.selectAppUpdateCandidate(releases, "1.0.0", 1, repo, UpdateChannel.STABLE)?.second
        assertNotNull(onStable)
        assertFalse(onStable!!.isUpdateAvailable)
        assertEquals("v1.0.0", onStable.tagName)

        val onCi = GitHubClient.selectAppUpdateCandidate(releases, "1.0.1-ci.1.aaaaaaa", 2, repo, UpdateChannel.CI)?.second
        assertNotNull(onCi)
        assertTrue(onCi!!.isUpdateAvailable)
        assertTrue(onCi.isPrerelease)
        assertEquals("v1.0.1-ci.2.bbbbbbb", onCi.tagName)

        // Same versionCode CI -> Stable upgrade must still be offered via semver tie-break.
        val sameCodeStable = GitHubRelease(
            id = 4L,
            tagName = "v1.0.2",
            body = "<!-- version-code:19 -->",
            prerelease = false,
            assets = listOf(ReleaseAsset(id = 14L, name = "Bootkit-v1.0.2.apk", size = 100L, downloadUrl = "https://github.com/$repo/releases/download/v1.0.2/Bootkit-v1.0.2.apk")),
        )
        val upgradeFromCi = GitHubClient.selectAppUpdateCandidate(
            listOf(sameCodeStable),
            "1.0.2-ci.6.37ae8ef",
            19,
            repo,
            UpdateChannel.STABLE,
        )?.second
        assertTrue(upgradeFromCi!!.isUpdateAvailable)
        val alreadyOnStable = GitHubClient.selectAppUpdateCandidate(
            listOf(sameCodeStable),
            "1.0.2",
            19,
            repo,
            UpdateChannel.STABLE,
        )?.second
        assertFalse(alreadyOnStable!!.isUpdateAvailable)

        val key = UpdateNotifier.notificationKey(UpdateChannel.CI, onCi)
        assertTrue(UpdateNotifier.shouldNotifyUpdate(UpdateChannel.CI, onCi, ""))
        assertFalse(UpdateNotifier.shouldNotifyUpdate(UpdateChannel.CI, onCi, key))
        assertFalse(UpdateNotifier.shouldNotifyUpdate(UpdateChannel.CI, onCi, UpdateNotifier.tagKey(UpdateChannel.CI, onCi.tagName)))

        assertTrue(GitHubClient.isAllowedReleaseDownloadUrl("https://github.com/$repo/releases/download/v1.0.0/Bootkit-v1.0.0.apk", repo))
        assertFalse(GitHubClient.isAllowedReleaseDownloadUrl("https://github.com/$repo/releases/download/../evil/a.apk", repo))
        assertFalse(GitHubClient.isAllowedReleaseDownloadUrl("https://github.com/$repo/releases/download/%2e%2e/a.apk", repo))
    }

    @Test
    fun detectDeviceSourceLabelAndBackupAndYamlFlowArrayWork() {
        assertEquals("AOSPA", ReleaseParser.detectDeviceSourceLabel("AOSPA uvita", "5.10.226-calcite"))
        assertEquals("Bianca", ReleaseParser.detectDeviceSourceLabel("CP2A.260605.016", "6.6.165-android15-[Re]Shinomiya"))
        assertEquals("Melt", ReleaseParser.detectDeviceSourceLabel("ArcvelleOS-16", "5.10.226"))
        assertEquals("LineageOS", ReleaseParser.detectDeviceSourceLabel("lineage_marble-userdebug", "5.10.226"))
        assertEquals("crDroid", ReleaseParser.detectDeviceSourceLabel("", "5.10.226", "ro.crdroid.version=11.0"))
        assertEquals("", ReleaseParser.detectDeviceSourceLabel("HyperOS OS3.0.5.0", "5.10.226-android12"))

        val backupScript = FlashEngine.buildBackupPartitionScript("_a", "boot", "/sdcard/x/boot.img")
        assertTrue(backupScript.contains("EXPECTED_SZ="))
        assertTrue(backupScript.contains("trap cleanup_tmp EXIT"))

        val partScript = FlashEngine.buildFlashPartitionScript("_a", "boot", "/sdcard/boot.img", 1024L, "b".repeat(64))
        assertTrue(partScript.contains("cp -Pf"))
        assertTrue(partScript.contains("became a symlink"))

        val flowYaml = """
            name: Flow Test # comment
            on: [push, workflow_dispatch] # inline
        """.trimIndent()
        val parsed = WorkflowSchemaParser.parseWorkflowDispatch(flowYaml)
        assertEquals("Flow Test", parsed.displayName)
        assertTrue(parsed.supportsDispatch)

        val shortDone = WorkflowRunSummary(id = 12L, name = "Fast", status = "completed", conclusion = "success")
        assertEquals(listOf(12L), WorkflowNotifier.findTransitionedRuns(mapOf(10L to "completed:success"), listOf(shortDone)).map { it.id })
        assertFalse(WorkflowNotifier.isTransientWorkerError(IOException("HTTP 404: Not Found")))
        assertTrue(WorkflowNotifier.isTransientWorkerError(IOException("timeout")))
    }

    @Test
    fun workflowNotifierDetectsTransitionsWithoutInitialSpam() {
        val running = WorkflowRunSummary(id = 10L, name = "Build", status = "in_progress", conclusion = null)
        val doneOk = running.copy(status = "completed", conclusion = "success")
        val oldDone = WorkflowRunSummary(id = 9L, name = "Old", status = "completed", conclusion = "success")

        assertTrue(WorkflowNotifier.findTransitionedRuns(emptyMap(), listOf(oldDone, doneOk)).isEmpty())

        val prev = mapOf(9L to "completed:success", 10L to "in_progress:")
        val transitioned = WorkflowNotifier.findTransitionedRuns(prev, listOf(oldDone, doneOk))
        assertEquals(listOf(10L), transitioned.map { it.id })

        val merged = WorkflowNotifier.mergeStates(prev, listOf(oldDone, doneOk))
        assertEquals("completed:success", merged[10L])
        assertTrue(WorkflowNotifier.findTransitionedRuns(merged, listOf(oldDone, doneOk)).isEmpty())
    }

    @Test
    fun actionsModelsDeserializeGitHubPayloads() {
        val wfJson = """{"total_count":1,"workflows":[{"id":452,"name":"Build Kernel AOSP","path":".github/workflows/build-aosp.yml","state":"active","html_url":"https://github.com/tekocheng/kernel-builder/blob/main/.github/workflows/build-aosp.yml"}]}"""
        val wfResp = ReleaseParser.json.decodeFromString(GitHubWorkflowsResponse.serializer(), wfJson)
        assertEquals(1, wfResp.workflows.size)
        assertEquals("Build Kernel AOSP", wfResp.workflows[0].name)

        val runsJson = """{"total_count":1,"workflow_runs":[{"id":530,"name":"Build","display_title":"Build","head_branch":"main","head_sha":"06cbba2","run_number":24,"status":"in_progress","conclusion":null,"event":"workflow_dispatch","html_url":"https://github.com/tekocheng/kernel-builder/actions/runs/530","created_at":"2026-12-31T21:45:31Z","updated_at":"2026-12-31T21:46:54Z"}]}"""
        val runsResp = ReleaseParser.json.decodeFromString(WorkflowRunsResponse.serializer(), runsJson)
        assertEquals(1, runsResp.workflowRuns.size)
        assertNull(runsResp.workflowRuns[0].conclusion)

        val jobsJson = """{"total_count":1,"jobs":[{"id":99,"name":"Plan","status":"completed","conclusion":"success","html_url":"https://github.com/tekocheng/kernel-builder/actions/runs/530/job/99","steps":[{"name":"Checkout","status":"completed","conclusion":"success","number":1}]}]}"""
        val jobsResp = ReleaseParser.json.decodeFromString(WorkflowJobsResponse.serializer(), jobsJson)
        assertEquals(1, jobsResp.jobs[0].steps.size)
        assertEquals("Checkout", jobsResp.jobs[0].steps[0].name)
    }

    @Test
    fun deleteReleaseBlocksProtectedTagsAndBlankPat() {
        val client = GitHubClient()
        var blockedTag = false
        try {
            kotlinx.coroutines.runBlocking {
                client.deleteRelease("tekocheng/kernel-builder", "ghp_dummy", 1L, "melt-seed", false)
            }
        } catch (e: IOException) {
            blockedTag = e.message.orEmpty().contains("protected")
        }
        assertTrue(blockedTag)

        var blockedBlank = false
        try {
            kotlinx.coroutines.runBlocking {
                client.deleteReleaseAsset("tekocheng/kernel-builder", "   ", 1L)
            }
        } catch (e: IOException) {
            blockedBlank = e.message.orEmpty().contains("PAT")
        }
        assertTrue(blockedBlank)

        var blockedUpdateTag = false
        try {
            kotlinx.coroutines.runBlocking {
                client.updateRelease("tekocheng/kernel-builder", "ghp_dummy", 1L, "melt-seed", draft = false)
            }
        } catch (e: IOException) {
            blockedUpdateTag = e.message.orEmpty().contains("protected")
        }
        assertTrue(blockedUpdateTag)

        val origBody = "<!-- release-audit:{\"device\":\"marble\"} -->\n\nOld caption"
        val merged = ReleaseParser.mergeNotesWithHiddenMarkers(origBody, "Updated caption")
        assertTrue(merged.startsWith("<!-- release-audit:{\"device\":\"marble\"} -->"))
        assertTrue(merged.endsWith("Updated caption"))
        assertEquals("Updated caption", ReleaseParser.stripMarkers(merged))
        assertEquals("Plain caption", ReleaseParser.mergeNotesWithHiddenMarkers("No marker", "Plain caption"))

        val wfInputs = BootkitViewModel.buildPromoteWorkflowInputs(" marble-bianca-r1 ")
        assertEquals(
            mapOf("tag" to "marble-bianca-r1", "send_public" to "true", "dry_run" to "false", "force" to "false"),
            wfInputs,
        )

        assertTrue(GitHubClient.isMissingRefError(404, """{"message":"Not Found"}"""))
        assertTrue(GitHubClient.isMissingRefError(422, """{"message":"Reference does not exist"}"""))
        assertFalse(GitHubClient.isMissingRefError(422, """{"message":"Validation Failed"}"""))
        assertFalse(GitHubClient.isMissingRefError(403, """{"message":"Forbidden"}"""))
    }

    @Test
    fun refreshStaleCooldownAndAppChangelogMappingWork() {
        assertTrue(BootkitViewModel.isRefreshStale(0L, 1_000L, 30_000L))
        assertFalse(BootkitViewModel.isRefreshStale(10_000L, 39_999L, 30_000L))
        assertTrue(BootkitViewModel.isRefreshStale(10_000L, 40_000L, 30_000L))

        val releases = listOf(
            GitHubRelease(
                id = 1L,
                tagName = "v1.0.2-ci.5.b85e43c",
                name = "Bootkit CI 1.0.2-ci.5.b85e43c",
                body = "<!-- version-code:5 -->\n- Harden AK3 fd 3",
                draft = false,
                prerelease = true,
                publishedAt = "2027-01-02T03:35:00Z",
            ),
            GitHubRelease(
                id = 2L,
                tagName = "v1.0.2-draft",
                draft = true,
            ),
        )
        val entries = GitHubClient.toAppChangelogEntries(releases, "tekocheng/bootkit")
        assertEquals(1, entries.size)
        assertEquals("1.0.2-ci.5.b85e43c", entries[0].version)
        assertEquals("2027-01-02", entries[0].publishedDate)
        assertTrue(entries[0].isPrerelease)
        assertEquals("- Harden AK3 fd 3", entries[0].notes)
        assertEquals("https://github.com/tekocheng/bootkit/releases/tag/v1.0.2-ci.5.b85e43c", entries[0].releaseUrl)

        assertEquals("fallback.zip", BootkitViewModel.sanitizeFileName("..", "fallback.zip"))
        assertEquals("fallback.zip", BootkitViewModel.sanitizeFileName(".", "fallback.zip"))
        assertEquals("evil.zip", BootkitViewModel.sanitizeFileName("../evil.zip", "fallback.zip"))
        assertEquals("KSU-Next.zip", BootkitViewModel.sanitizeFileName("KSU-Next.zip", "fallback.zip"))
    }

    @Test
    fun inspectBootImageAndZipIntegrityAndHttpRedirectWork() {
        val bootFile = File.createTempFile("bootkit-boot-", ".img")
        try {
            val buf = ByteArray(8192 + 64)
            "ANDROID!".toByteArray(Charsets.US_ASCII).copyInto(buf, 0)
            val le = ByteBuffer.wrap(buf).order(ByteOrder.LITTLE_ENDIAN)
            le.putInt(8, 4096) // kernel_size
            le.putInt(12, 0) // ramdisk_size
            val osPacked = ((15 shl 14) shl 11) or ((26 shl 4) or 1) // Android 15.0.0, 2026-01
            le.putInt(16, osPacked)
            le.putInt(40, 3) // header_version v3
            "console=ttyMSM0".toByteArray(Charsets.US_ASCII).copyInto(buf, 44)
            "Linux version 6.6.42-android15 (clang)\u0000KernelSU SUSFS".toByteArray(Charsets.US_ASCII).copyInto(buf, 4096)
            "AVBf".toByteArray(Charsets.US_ASCII).copyInto(buf, 8192)
            bootFile.writeBytes(buf)

            val insp = kotlinx.coroutines.runBlocking { FlashEngine.inspectBootImage(bootFile, "boot.img") }
            assertTrue(insp.ok)
            assertEquals("ANDROID!", insp.magic)
            assertEquals(3, insp.headerVersion)
            assertEquals("15.0.0", insp.osVersion)
            assertEquals("2026-01", insp.securityPatch)
            assertEquals("console=ttyMSM0", insp.cmdline)
            assertEquals("Linux version 6.6.42-android15 (clang)", insp.kernelVersionBanner)
            assertTrue(insp.hasAvbFooter)
            assertTrue("KernelSU" in insp.detectedPatches)
            assertTrue("SUSFS" in insp.detectedPatches)
            assertEquals(64, insp.sha256.length)
        } finally {
            bootFile.delete()
        }

        val validZip = File.createTempFile("bootkit-ak3-", ".zip")
        val missingBinZip = File.createTempFile("bootkit-nobin-", ".zip")
        val corruptZip = File.createTempFile("bootkit-corrupt-", ".zip")
        try {
            ZipOutputStream(validZip.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("META-INF/com/google/android/update-binary"))
                zos.write("#!/sbin/sh\necho ok\n".toByteArray())
                zos.closeEntry()
            }
            assertNull(FlashEngine.validateAnyKernelZipIntegrity(validZip))

            ZipOutputStream(missingBinZip.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("README.txt"))
                zos.write("hello".toByteArray())
                zos.closeEntry()
            }
            assertNotNull(FlashEngine.validateAnyKernelZipIntegrity(missingBinZip))

            corruptZip.writeBytes("not a zip".toByteArray())
            assertNotNull(FlashEngine.validateAnyKernelZipIntegrity(corruptZip))
        } finally {
            validZip.delete()
            missingBinZip.delete()
            corruptZip.delete()
        }

        val hopHeaders = mutableListOf<Map<String, String>>()
        val hopMethods = mutableListOf<String>()
        BootkitHttp.execute(
            url = "https://api.github.com/start",
            method = "POST",
            headers = mapOf("Authorization" to "Bearer secret", "Cookie" to "sid=1", "Accept" to "*/*"),
            jsonBody = "{}",
            connectionFactory = { uri ->
                val isFirst = uri.host == "api.github.com"
                object : HttpURLConnection(uri.toURL()) {
                    private val props = linkedMapOf<String, String>()
                    override fun disconnect() {}
                    override fun usingProxy(): Boolean = false
                    override fun connect() {}
                    override fun setRequestProperty(key: String?, value: String?) {
                        if (key != null && value != null) props[key] = value
                    }
                    override fun getRequestProperty(key: String?): String? =
                        props.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }?.value
                    override fun getOutputStream(): OutputStream = ByteArrayOutputStream()
                    override fun getResponseCode(): Int {
                        hopHeaders += props.toMap()
                        hopMethods += requestMethod
                        return if (isFirst) 303 else 200
                    }
                    override fun getHeaderField(name: String?): String? =
                        if (isFirst && name.equals("Location", ignoreCase = true)) {
                            "https://objects.githubusercontent.com/blob"
                        } else null
                    override fun getInputStream(): InputStream = ByteArrayInputStream("ok".toByteArray())
                }
            },
        ).use { resp ->
            assertEquals(200, resp.code)
            assertEquals("objects.githubusercontent.com", resp.finalUri.host)
            assertEquals("ok", BootkitHttp.readBoundedString(resp, 1024L, "test"))
        }
        assertEquals(listOf("POST", "GET"), hopMethods)
        assertEquals("Bearer secret", hopHeaders[0]["Authorization"])
        assertNull(hopHeaders[1]["Authorization"])
        assertNull(hopHeaders[1]["Cookie"])
        assertEquals("*/*", hopHeaders[1]["Accept"])
    }

    @Test
    fun pushManagerResolvesModesAndParsesPayloads() {
        assertEquals(
            PushServiceType.GOOGLE_FCM,
            PushManager.resolveEffectiveService(PushServiceType.AUTO, gmsAvailable = true, firebaseConfigured = true),
        )
        assertEquals(
            PushServiceType.IN_APP,
            PushManager.resolveEffectiveService(PushServiceType.AUTO, gmsAvailable = true, firebaseConfigured = false),
        )
        assertEquals(
            PushServiceType.IN_APP,
            PushManager.resolveEffectiveService(PushServiceType.AUTO, gmsAvailable = false, firebaseConfigured = false),
        )
        assertEquals(
            PushServiceType.IN_APP,
            PushManager.resolveEffectiveService(PushServiceType.GOOGLE_FCM, gmsAvailable = true, firebaseConfigured = false),
        )
        assertEquals(
            PushServiceType.IN_APP,
            PushManager.resolveEffectiveService(PushServiceType.IN_APP, gmsAvailable = true, firebaseConfigured = true),
        )

        val wfMsg = PushManager.parsePushPayloadMap(
            mapOf(
                "type" to "workflow_run",
                "repo" to "tekocheng/kernel-builder",
                "run_id" to "53260332735",
                "title" to "Build: success",
                "body" to "Run #42 done",
                "conclusion" to "success",
                "url" to "https://github.com/tekocheng/kernel-builder/actions/runs/53260332735",
            ),
        )
        assertNotNull(wfMsg)
        assertEquals("workflow_run", wfMsg!!.type)
        assertEquals(53260332735L, wfMsg.runId)
        assertEquals("success", wfMsg.conclusion)
        assertNull(PushManager.parsePushPayloadMap(mapOf("type" to "")))

        assertFalse(PushManager.shouldDeliverPush("workflow_run", NotifyMode.OFF, NotifyMode.ALWAYS, "1.0.2", ""))
        assertFalse(PushManager.shouldDeliverPush("workflow_run", NotifyMode.FOREGROUND, NotifyMode.ALWAYS, "1.0.2", ""))
        assertTrue(PushManager.shouldDeliverPush("workflow_run", NotifyMode.ALWAYS, NotifyMode.OFF, "1.0.2", ""))
        assertFalse(PushManager.shouldDeliverPush("app_update", NotifyMode.ALWAYS, NotifyMode.OFF, "1.0.2", "v1.0.3"))
        assertFalse(PushManager.shouldDeliverPush("app_update", NotifyMode.ALWAYS, NotifyMode.FOREGROUND, "1.0.2", "v1.0.3"))
        assertFalse(PushManager.shouldDeliverPush("app_update", NotifyMode.OFF, NotifyMode.ALWAYS, "1.0.2", "v1.0.2"))
        assertTrue(PushManager.shouldDeliverPush("app_update", NotifyMode.OFF, NotifyMode.ALWAYS, "1.0.2", "v1.0.3"))
        assertTrue(PushManager.shouldDeliverPush("test", NotifyMode.OFF, NotifyMode.OFF, "1.0.2", ""))

        assertEquals("bootkit_wf_tekocheng_kernel-builder", PushManager.fcmRepoTopic("tekocheng/kernel-builder"))
        assertEquals("", PushManager.fcmRepoTopic("invalid"))
        assertEquals(setOf("bootkit_app_stable"), PushManager.fcmAppTopics(UpdateChannel.STABLE))
        assertEquals(setOf("bootkit_app_stable", "bootkit_app_ci"), PushManager.fcmAppTopics(UpdateChannel.CI))
    }
}
