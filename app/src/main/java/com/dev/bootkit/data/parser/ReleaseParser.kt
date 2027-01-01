package com.dev.bootkit.data.parser

import com.dev.bootkit.data.model.GitHubRelease
import com.dev.bootkit.data.model.ReleaseAsset
import com.dev.bootkit.data.model.ReleaseAuditMarker
import com.dev.bootkit.data.model.ReleaseViewItem
import kotlinx.serialization.json.Json
import java.util.Locale

object ReleaseParser {
    val IGNORED_TAGS = setOf(
        "melt-seed",
        "telegram-channel-state",
        "telegram-news-state",
    )

    val SOURCE_LABELS = listOf(
        "All",
        "AOSPA",
        "AOSPA LKM",
        "Bianca",
        "Evolution X",
        "PixelOS",
        "LineageOS",
        "crDroid",
        "InfinityX",
        "Lunaris",
        "Bouquet",
        "Melt",
        "Custom",
    )

    private val SOURCE_KEY_TO_LABEL = mapOf(
        "aospa-shadedark" to "AOSPA",
        "aospa" to "AOSPA",
        "aospa-lkm" to "AOSPA LKM",
        "bianca" to "Bianca",
        "shinkai" to "Bianca",
        "evolutionx" to "Evolution X",
        "pixelos" to "PixelOS",
        "lineage" to "LineageOS",
        "crdroid" to "crDroid",
        "infinityx" to "InfinityX",
        "lunaris" to "Lunaris",
        "bouquet" to "Bouquet",
        "melt" to "Melt",
        "custom" to "Custom",
    )

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val AUDIT_MARKER_RE = Regex("""<!--\s*release-audit:(\{(?:(?!-->)[\s\S])*?\})\s*-->""")
    private val UNAME_TABLE_RE = Regex("""\*?\*?Kernel\s+`uname`\*?\*?\s*\|\s*`([^`]+)`""", RegexOption.IGNORE_CASE)
    private val VERMAGIC_LINE_RE = Regex("""^\s*-\s*\*?\*?Vermagic:?\*?\*?\s*`([^`]+)`""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val ZIP_SHA_ROW_RE = Regex("""\|\s*\*?\*?ZIP\s*(?:&|and)\s*SHA-256\*?\*?\s*\|\s*[^\n]*?`([0-9a-f]{64})`""", RegexOption.IGNORE_CASE)
    private val BOOT_IMG_SHA_RE = Regex("""`([^`\s]+\.img)`[^\n]*?`([0-9a-f]{64})`""", RegexOption.IGNORE_CASE)
    private val SHASUM_LINE_RE = Regex("""^[ \t]*([0-9a-f]{64})[ \t]+\*?([^\s`]+)[ \t]*$""", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
    private val BULLET_SHA_RE = Regex("""`([^`\s]+\.(?:zip|img))`[^\n]*?`([0-9a-f]{64})`""", RegexOption.IGNORE_CASE)
    private val ANY_SHA_RE = Regex("""\b([0-9a-f]{64})\b""", RegexOption.IGNORE_CASE)
    private val HIDDEN_MARKER_RE = Regex("""<!--\s*[a-zA-Z0-9_-]+:(?:(?!-->)[\s\S])*?-->""")

    fun parseAuditMarker(body: String?): ReleaseAuditMarker? {
        if (body.isNullOrBlank()) return null
        val match = AUDIT_MARKER_RE.find(body) ?: return null
        return runCatching {
            json.decodeFromString(ReleaseAuditMarker.serializer(), match.groupValues[1])
        }.getOrNull()
    }

    fun parseUnameFromBody(body: String?): String {
        if (body.isNullOrBlank()) return ""
        val raw = (UNAME_TABLE_RE.find(body) ?: VERMAGIC_LINE_RE.find(body))?.groupValues?.getOrNull(1)?.trim().orEmpty()
        return if (raw.equals("n/a", ignoreCase = true)) "" else raw
    }

    private fun normalizeAssetName(raw: String): String =
        raw.trim().substringAfterLast('/').substringAfterLast('\\')

    fun parseShaMap(body: String?): Map<String, String> {
        val map = linkedMapOf<String, String>()
        if (body.isNullOrBlank()) return map
        val sections = body.split(Regex("""(?m)^###\s+`""")).drop(1)
        for (sec in sections) {
            val nameMatch = Regex("""^([^`]+)`""").find(sec)
            if (nameMatch != null) {
                val assetName = normalizeAssetName(nameMatch.groupValues[1])
                val zipRow = ZIP_SHA_ROW_RE.find(sec)?.groupValues?.getOrNull(1)
                val fallback = if (!Regex("""Fastboot\s+`boot\.img`""", RegexOption.IGNORE_CASE).containsMatchIn(sec)) {
                    sec.lineSequence().firstOrNull { line ->
                        (line.contains(assetName, ignoreCase = true) || line.contains("zip", ignoreCase = true)) &&
                            ANY_SHA_RE.containsMatchIn(line)
                    }?.let { ANY_SHA_RE.find(it)?.groupValues?.getOrNull(1) }
                } else {
                    null
                }
                val sha = zipRow ?: fallback
                if (assetName.isNotEmpty() && !sha.isNullOrBlank()) {
                    map[assetName] = sha.lowercase(Locale.US)
                }
            }
            for (bm in BOOT_IMG_SHA_RE.findAll(sec)) {
                val name = normalizeAssetName(bm.groupValues[1])
                if (name.isNotEmpty()) map.putIfAbsent(name, bm.groupValues[2].lowercase(Locale.US))
            }
        }
        for (sm in SHASUM_LINE_RE.findAll(body)) {
            val name = normalizeAssetName(sm.groupValues[2])
            if (name.isNotEmpty()) map.putIfAbsent(name, sm.groupValues[1].lowercase(Locale.US))
        }
        for (m in BULLET_SHA_RE.findAll(body)) {
            val name = normalizeAssetName(m.groupValues[1])
            if (name.isNotEmpty()) map.putIfAbsent(name, m.groupValues[2].lowercase(Locale.US))
        }
        return map
    }

    fun stripMarkers(body: String?): String {
        if (body.isNullOrBlank()) return ""
        return HIDDEN_MARKER_RE.replace(body, "").trim()
    }

    fun detectDeviceSourceLabel(
        romDisplay: String,
        unameRelease: String,
        extraProps: String = "",
    ): String {
        val hay = "$romDisplay $unameRelease $extraProps".lowercase(Locale.US)
        return when {
            hay.contains("aospa") || hay.contains("paranoid") || hay.contains("calcite") ||
                hay.contains("beryl") || hay.contains("vauxite") -> "AOSPA"
            hay.contains("bianca") || hay.contains("shinkai") || hay.contains("shinomiya") -> "Bianca"
            hay.contains("evolutionx") || hay.contains("evolution-x") || hay.contains("evolution x") ||
                hay.contains("evox") || hay.contains("ro.evolution") -> "Evolution X"
            hay.contains("pixelos") || hay.contains("pixel-os") || hay.contains("pixel os") -> "PixelOS"
            hay.contains("lineage") -> "LineageOS"
            hay.contains("crdroid") -> "crDroid"
            hay.contains("infinityx") || hay.contains("infinity-x") || hay.contains("infinity x") -> "InfinityX"
            hay.contains("lunaris") -> "Lunaris"
            hay.contains("bouquet") -> "Bouquet"
            hay.contains("melt") || hay.contains("arcvelle") || hay.contains("glow") -> "Melt"
            else -> ""
        }
    }

    fun detectSourceLabel(rel: GitHubRelease, marker: ReleaseAuditMarker?): String {
        val markerSrc = marker?.source?.trim()?.lowercase(Locale.US).orEmpty()
        SOURCE_KEY_TO_LABEL[markerSrc]?.let { return it }
        val tag = rel.tagName.lowercase(Locale.US)
        val hay = "$tag ${rel.name.orEmpty().lowercase(Locale.US)} ${rel.assets.joinToString(" ") { it.name.lowercase(Locale.US) }}"
        return when {
            tag.startsWith("lkm-") || hay.contains("aospa-lkm") || hay.contains("kernelsu-lkm") -> "AOSPA LKM"
            hay.contains("aospa") || hay.contains("calcite") || hay.contains("beryl") || hay.contains("vauxite") -> "AOSPA"
            hay.contains("bianca") || hay.contains("shinkai") || hay.contains("shinomiya") -> "Bianca"
            hay.contains("evolutionx") || hay.contains("evolution-x") || hay.contains("evox") -> "Evolution X"
            hay.contains("pixelos") || hay.contains("pixel-os") -> "PixelOS"
            hay.contains("lineage") -> "LineageOS"
            hay.contains("crdroid") -> "crDroid"
            hay.contains("infinityx") -> "InfinityX"
            hay.contains("lunaris") -> "Lunaris"
            hay.contains("bouquet") -> "Bouquet"
            hay.contains("melt") || hay.contains("glow") -> "Melt"
            else -> "Custom"
        }
    }

    fun detectManagerLabel(rel: GitHubRelease, marker: ReleaseAuditMarker?, sourceLabel: String): String {
        if (sourceLabel == "AOSPA LKM") return "LKM"
        val entries = marker?.entries.orEmpty()
        if (entries.isNotEmpty()) {
            if (entries.any { it.zipName.lowercase(Locale.US).let { z -> z.contains("-multi-") || z.contains("-multi.") } }) {
                return "Multi"
            }
            val mgrs = entries.mapNotNull { entry ->
                val idx = entry.key.indexOf('/')
                if (idx >= 0) entry.key.substring(idx + 1).trim().lowercase(Locale.US) else null
            }.distinct()
            if (mgrs.any { it.contains(",") } || mgrs.size > 1) return "Multi"
            when (mgrs.firstOrNull()) {
                "kernelsu-next" -> return "KernelSU-Next"
                "sukisu-nova" -> return "SukiSU-Nova"
                "bakasu" -> return "BakaSU"
                "breksu" -> return "BreKSU"
                "kernelsu" -> return "KernelSU"
                "none" -> return "Stock"
            }
        }
        val probe = "${rel.name.orEmpty()} ${rel.assets.joinToString(" ") { it.name }}".lowercase(Locale.US)
        return when {
            probe.contains("-multi-") || probe.endsWith("-multi") || probe.contains("menu") -> "Multi"
            probe.contains("kernelsu-next") || probe.contains("ksunext") -> "KernelSU-Next"
            probe.contains("sukisu") -> "SukiSU-Nova"
            probe.contains("bakasu") -> "BakaSU"
            probe.contains("breksu") -> "BreKSU"
            probe.contains("kernelsu") || Regex("""\bksu\b""").containsMatchIn(probe) -> "KernelSU"
            sourceLabel == "Melt" || sourceLabel == "Bouquet" -> "Multi"
            else -> "Stock"
        }
    }

    fun pickPrimaryAsset(rel: GitHubRelease): ReleaseAsset? {
        val zips = rel.assets.filter { a ->
            val low = a.name.lowercase(Locale.US)
            low.endsWith(".zip") && !low.startsWith("restore-boot-")
        }
        return zips.firstOrNull { !it.name.lowercase(Locale.US).startsWith("nomount-") }
            ?: zips.firstOrNull()
            ?: rel.assets.firstOrNull { it.name.lowercase(Locale.US).endsWith(".img") }
    }

    fun toViewItem(rel: GitHubRelease): ReleaseViewItem {
        val body = rel.body.orEmpty()
        val marker = parseAuditMarker(body)
        val sourceLabel = detectSourceLabel(rel, marker)
        val managerLabel = detectManagerLabel(rel, marker, sourceLabel)
        val uname = parseUnameFromBody(body)
        val shaMap = parseShaMap(body)
        val primary = pickPrimaryAsset(rel)
        val primarySha = primary?.let { shaMap[it.name].orEmpty() }.orEmpty()
        val kmiStatus = marker?.entries?.firstNotNullOfOrNull { it.kmi?.status?.takeIf(String::isNotBlank) }.orEmpty()
        val badges = buildList {
            add(sourceLabel)
            if (managerLabel.isNotBlank()) add(managerLabel)
            val entry = marker?.entries?.firstOrNull()
            if (entry?.susfs == "y" || body.contains("SUSFS", ignoreCase = true)) add("SUSFS")
            if (entry?.nomount == "y" || body.contains("NoMount", ignoreCase = true)) add("NoMount")
            if (kmiStatus.equals("ok", ignoreCase = true)) add("KMI OK")
            if (rel.prerelease) add("Beta")
        }.distinct()
        return ReleaseViewItem(
            release = rel,
            marker = marker,
            sourceLabel = sourceLabel,
            managerLabel = managerLabel,
            uname = uname,
            shaMap = shaMap,
            primarySha256 = primarySha,
            kmiStatus = kmiStatus,
            badges = badges,
            cleanNotes = stripMarkers(body),
            publishedDate = (rel.publishedAt ?: rel.createdAt).orEmpty().take(10),
        )
    }

    fun formatSizeCompact(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        if (bytes < 1024L * 1024L) return String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
        val gib = 1024.0 * 1024.0 * 1024.0
        if (bytes >= gib) return String.format(Locale.US, "%.1f GiB", bytes / gib)
        return String.format(Locale.US, "%.2f MiB", bytes / (1024.0 * 1024.0))
    }

    private val CI_BUILD_RE = Regex("""^ci\.(\d+)(?:\.[0-9A-Za-z-]+)?$""", RegexOption.IGNORE_CASE)

    fun isPrereleaseVersion(raw: String): Boolean {
        val clean = raw.trim().trimStart('v', 'V').substringBefore('+')
        return '-' in clean
    }

    fun compareSemver(a: String, b: String): Int {
        val cleanA = a.trim().trimStart('v', 'V').substringBefore('+')
        val cleanB = b.trim().trimStart('v', 'V').substringBefore('+')
        val pa = cleanA.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val pb = cleanB.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        val preA = cleanA.substringAfter('-', missingDelimiterValue = "")
        val preB = cleanB.substringAfter('-', missingDelimiterValue = "")
        if (preA.isEmpty() && preB.isEmpty()) return 0
        if (preA.isEmpty()) return 1
        if (preB.isEmpty()) return -1
        val ciA = CI_BUILD_RE.matchEntire(preA)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val ciB = CI_BUILD_RE.matchEntire(preB)?.groupValues?.getOrNull(1)?.toIntOrNull()
        return if (ciA != null && ciB != null) ciA.compareTo(ciB) else preA.compareTo(preB)
    }
}
