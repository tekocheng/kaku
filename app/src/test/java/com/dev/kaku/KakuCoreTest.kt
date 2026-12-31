package com.dev.kaku

import com.dev.kaku.data.flash.FlashEngine
import com.dev.kaku.data.flash.RootShell
import com.dev.kaku.data.model.GitHubRelease
import com.dev.kaku.data.model.ReleaseAsset
import com.dev.kaku.data.model.WorkflowInputType
import com.dev.kaku.data.network.GitHubClient
import com.dev.kaku.data.network.KakuHttp
import com.dev.kaku.data.parser.ReleaseParser
import com.dev.kaku.data.parser.WorkflowSchemaParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URI

class KakuCoreTest {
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
    fun kakuHttpStripsAuthAcrossOriginsAndRejectsHttp() {
        val api = URI("https://api.github.com/repos/tekocheng/kernel-builder")
        val sameOrigin = URI("https://api.github.com/other")
        val azure = URI("https://results.actions.githubusercontent.com/blob")
        val diffPort = URI("https://api.github.com:8443/other")
        assertFalse(KakuHttp.shouldStripAuthOnRedirect(api, sameOrigin))
        assertTrue(KakuHttp.shouldStripAuthOnRedirect(api, azure))
        assertTrue(KakuHttp.shouldStripAuthOnRedirect(api, diffPort))

        var rejected = false
        try {
            KakuHttp.parseHttpsUri("http://example.com/file.zip")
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
        assertEquals("a".repeat(64), item.primarySha256)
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
        assertTrue(ak3.contains(RootShell.shellQuote("/sdcard/a'b.zip")))
        assertTrue(ak3.contains("EXPECTED_SHA=${RootShell.shellQuote(sha)}"))

        val partScript = FlashEngine.buildFlashPartitionScript("_a", "boot", "/sdcard/boot.img", 1024L, sha)
        assertTrue(partScript.contains("Verifying flashed bytes via SHA-256 read-back..."))
        assertTrue(partScript.contains("Zero-filling trailing partition bytes..."))
        assertTrue(partScript.contains(FlashEngine.STAGING_ROOT))
    }

    @Test
    fun sha256SumsAndSemverCompareWork() {
        val sha = "c".repeat(64)
        val sums = "$sha  Kaku-v1.0.1.apk\n"
        assertEquals(sha, WorkflowSchemaParser.parseSha256Sums(sums, "Kaku-v1.0.1.apk"))
        assertEquals("", WorkflowSchemaParser.parseSha256Sums(sums, "Other.apk"))
        assertTrue(ReleaseParser.compareSemver("1.0.0", "1.0.1") < 0)
        assertEquals(0, ReleaseParser.compareSemver("v1.2.0", "1.2.0"))
    }
}
