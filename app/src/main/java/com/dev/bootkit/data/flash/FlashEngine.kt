package com.dev.bootkit.data.flash

import android.os.Build
import android.system.Os
import com.dev.bootkit.data.model.BackupEntry
import com.dev.bootkit.data.model.BootImageInspection
import com.dev.bootkit.data.model.DeviceInfo
import com.dev.bootkit.data.model.FlashZipInspection
import com.dev.bootkit.data.model.ImageHeaderCheck
import com.dev.bootkit.data.model.RebootTarget
import com.dev.bootkit.data.model.SlotBootStatus
import com.dev.bootkit.data.model.SlotPartitionInfo
import com.dev.bootkit.data.model.SlotSnapshot
import com.dev.bootkit.data.parser.ReleaseParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipException
import java.util.zip.ZipFile

object FlashEngine {
    val ALLOWED_PARTITIONS = setOf(
        "boot",
        "init_boot",
        "vendor_boot",
        "vendor_kernel_boot",
        "recovery",
        "dtbo",
        "vbmeta",
        "vbmeta_system",
    )

    const val STAGING_ROOT = "/data/adb/bootkit/tmp"
    private const val MAX_AK3_UNCOMPRESSED_BYTES = 512L * 1024L * 1024L
    private const val MAX_AK3_ZIP_ENTRIES = 4096
    private val SHA256_HEX_RE = Regex("^[0-9a-f]{64}$")

    fun sanitizeCodename(raw: String): String =
        raw.replace(Regex("[^A-Za-z0-9._-]"), "").ifBlank { "device" }

    fun normalizeSlotSuffix(slotSuffix: String): String? = when (val s = slotSuffix.trim()) {
        "", "none" -> ""
        "_a", "_b" -> s
        else -> null
    }

    fun sanitizeBackupFilePrefix(prefix: String): String {
        val cleaned = prefix.trim()
            .replace(Regex("[^A-Za-z0-9._-]+"), "-")
            .replace(Regex("\\.{2,}"), "-")
            .replace(Regex("-{2,}"), "-")
            .trim('-', '.')
        return cleaned.ifEmpty { "backup" }.take(64)
    }

    suspend fun probeDevice(): DeviceInfo = withContext(Dispatchers.IO) {
        val codename = readProp("ro.product.device").ifBlank { Build.DEVICE.orEmpty() }.ifBlank { "unknown" }
        val model = Build.MODEL.orEmpty().ifBlank { codename }
        val androidVer = Build.VERSION.RELEASE.orEmpty().ifBlank { "unknown" }
        val slotSuffix = readProp("ro.boot.slot_suffix").ifBlank { "none" }
        var unameRel = runCatching { Os.uname()?.release.orEmpty() }.getOrDefault("")
        val hasRoot = RootShell.hasRoot()
        var rootLabel = "None"
        var selinux = ""
        val extraRomTokens = mutableListOf(
            readProp("ro.build.flavor"),
            readProp("ro.build.description"),
            readProp("ro.evolution.version"),
            readProp("ro.crdroid.version"),
            readProp("ro.infinity.version"),
            readProp("ro.lunaris.version"),
            readProp("ro.pixelos.version"),
        )
        var romDisplay = listOfNotNull(
            readProp("ro.aospa.version").takeIf { it.isNotBlank() }?.let { "AOSPA $it" },
            readProp("ro.evolution.version").takeIf { it.isNotBlank() }?.let { "Evolution X $it" },
            readProp("ro.crdroid.version").takeIf { it.isNotBlank() }?.let { "crDroid $it" },
            readProp("ro.infinity.version").takeIf { it.isNotBlank() }?.let { "InfinityX $it" },
            readProp("ro.lunaris.version").takeIf { it.isNotBlank() }?.let { "Lunaris $it" },
            readProp("ro.pixelos.version").takeIf { it.isNotBlank() }?.let { "PixelOS $it" },
            readProp("ro.lineage.version").takeIf { it.isNotBlank() }?.let { "LineageOS $it" },
            readProp("ro.mi.os.version.name").takeIf { it.isNotBlank() }?.let { "HyperOS $it" },
            readProp("ro.modversion").takeIf { it.isNotBlank() },
            Build.DISPLAY.orEmpty().takeIf { it.isNotBlank() },
        ).firstOrNull().orEmpty()
        if (hasRoot) {
            val probe = """
                if [ -x /data/adb/ksud ]; then
                  echo "ROOT=KernelSU"
                elif [ -x /data/adb/apd ]; then
                  echo "ROOT=APatch"
                elif [ -x /data/adb/magisk/magisk ] || command -v magisk >/dev/null 2>&1; then
                  echo "ROOT=Magisk"
                else
                  echo "ROOT=su"
                fi
                echo "UNAME=$(uname -r 2>/dev/null | head -n1)"
                echo "SELINUX=$(getenforce 2>/dev/null | head -n1)"
                echo "ROMSIG=$(getprop ro.aospa.version) $(getprop ro.evolution.version) $(getprop ro.crdroid.version) $(getprop ro.infinity.version) $(getprop ro.lunaris.version) $(getprop ro.pixelos.version) $(getprop ro.lineage.version) $(getprop ro.mi.os.version.name) $(getprop ro.modversion) $(getprop ro.build.flavor) $(getprop ro.build.description) $(getprop ro.bootimage.build.fingerprint)"
            """.trimIndent()
            for (line in RootShell.runCapture(probe, timeoutSeconds = 10L)) {
                when {
                    line.startsWith("ROOT=") -> rootLabel = line.removePrefix("ROOT=").trim().ifBlank { "su" }
                    line.startsWith("UNAME=") -> line.removePrefix("UNAME=").trim().takeIf { it.isNotEmpty() }?.let { unameRel = it }
                    line.startsWith("SELINUX=") -> selinux = line.removePrefix("SELINUX=").trim()
                    line.startsWith("ROMSIG=") -> line.removePrefix("ROMSIG=").trim().takeIf { it.isNotEmpty() }?.let { extraRomTokens += it }
                }
            }
        }
        val extraJoined = extraRomTokens.filter { it.isNotBlank() }.joinToString(" ")
        val detectedSource = ReleaseParser.detectDeviceSourceLabel(romDisplay, unameRel, extraJoined)
        if (romDisplay.isBlank() && detectedSource.isNotBlank()) romDisplay = detectedSource
        DeviceInfo(
            codename = codename,
            model = model,
            androidVersion = androidVer,
            romDisplay = romDisplay,
            detectedRomSource = detectedSource,
            activeSlot = slotSuffix,
            unameRelease = unameRel,
            hasRoot = hasRoot,
            rootLabel = rootLabel,
            selinux = selinux,
        )
    }

    fun computeSha256Sync(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { inp ->
            val buf = ByteArray(65536)
            while (true) {
                val n = inp.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun computeSha256(file: File): String = withContext(Dispatchers.IO) {
        computeSha256Sync(file)
    }

    suspend fun inspectZip(file: File, expectedSha256: String? = null): FlashZipInspection =
        withContext(Dispatchers.IO) {
            val actualSha = computeSha256Sync(file)
            val cleanExpected = expectedSha256?.trim()?.lowercase(Locale.US).orEmpty()
            val shaVerified = if (SHA256_HEX_RE.matches(cleanExpected)) actualSha == cleanExpected else null
            var hasUpdateBinary = false
            try {
                ZipFile(file).use { zf ->
                    val entries = zf.entries()
                    while (entries.hasMoreElements()) {
                        if (entries.nextElement().name == "META-INF/com/google/android/update-binary") {
                            hasUpdateBinary = true
                            break
                        }
                    }
                }
            } catch (_: ZipException) {
                hasUpdateBinary = false
            } catch (_: IOException) {
                hasUpdateBinary = false
            }
            FlashZipInspection(
                hasUpdateBinary = hasUpdateBinary,
                actualSha256 = actualSha,
                shaVerified = shaVerified,
            )
        }

    fun inspectPartitionImageHeader(file: File, partition: String): ImageHeaderCheck {
        if (!file.isFile || file.length() <= 0L) {
            return ImageHeaderCheck(blocked = true, recognized = false, summary = "Empty or missing file.")
        }
        val header = runCatching {
            val buf = ByteArray(16)
            file.inputStream().use { inp ->
                val n = inp.read(buf)
                if (n <= 0) ByteArray(0) else buf.copyOf(n)
            }
        }.getOrDefault(ByteArray(0))
        return inspectPartitionImageHeaderBytes(header, partition)
    }

    fun inspectPartitionImageHeaderBytes(header: ByteArray, partition: String): ImageHeaderCheck {
        if (header.size < 4) {
            return ImageHeaderCheck(blocked = true, recognized = false, summary = "File too small to be a partition image.")
        }
        val b0 = header[0].toInt() and 0xFF
        val b1 = header[1].toInt() and 0xFF
        val b2 = header[2].toInt() and 0xFF
        val b3 = header[3].toInt() and 0xFF
        val ascii8 = if (header.size >= 8) String(header, 0, 8, Charsets.US_ASCII) else ""
        val ascii4 = String(header, 0, 4, Charsets.US_ASCII)

        if (b0 == 0x50 && b1 == 0x4B && (b2 == 0x03 || b2 == 0x05 || b2 == 0x07)) {
            return ImageHeaderCheck(true, false, "ZIP/APK archive detected. Use Flash AnyKernel3 ZIP instead.")
        }
        if (b0 == 0x1F && b1 == 0x8B) {
            return ImageHeaderCheck(true, false, "GZIP archive detected. Extract the .img file first.")
        }
        if (header.size >= 6 && b0 == 0xFD && b1 == 0x37 && b2 == 0x7A && b3 == 0x58 &&
            (header[4].toInt() and 0xFF) == 0x5A && (header[5].toInt() and 0xFF) == 0x00
        ) {
            return ImageHeaderCheck(true, false, "XZ archive detected. Extract the .img file first.")
        }
        if (b0 == 0x28 && b1 == 0xB5 && b2 == 0x2F && b3 == 0xFD) {
            return ImageHeaderCheck(true, false, "ZSTD archive detected. Extract the .img file first.")
        }
        if (b0 == 0x7F && b1 == 0x45 && b2 == 0x4C && b3 == 0x46) {
            return ImageHeaderCheck(true, false, "ELF binary detected. Not a partition image.")
        }
        if ((b0 == 0x89 && b1 == 0x50 && b2 == 0x4E && b3 == 0x47) || (b0 == 0xFF && b1 == 0xD8 && b2 == 0xFF)) {
            return ImageHeaderCheck(true, false, "Media file (PNG/JPEG) detected. Not a partition image.")
        }
        if (b0 == 0x3A && b1 == 0xFF && b2 == 0x26 && b3 == 0xED) {
            return ImageHeaderCheck(true, false, "Android Sparse Image detected. Unsparse with simg2img first.")
        }

        val part = partition.trim().lowercase(Locale.US)
        val isDtbo = b0 == 0xD7 && b1 == 0xB7 && b2 == 0xAB && b3 == 0x1E
        val isFdt = b0 == 0xD0 && b1 == 0x0D && b2 == 0xFE && b3 == 0xED
        return when {
            ascii8 == "ANDROID!" && part in setOf("boot", "init_boot", "recovery") ->
                ImageHeaderCheck(false, true, "Valid Android $part image (ANDROID!).")
            ascii8 == "ANDROID!" ->
                ImageHeaderCheck(true, false, "Refused: ANDROID! boot image does not match partition '$part'.")
            ascii8 == "VNDRBOOT" && part in setOf("vendor_boot", "vendor_kernel_boot") ->
                ImageHeaderCheck(false, true, "Valid Android $part image (VNDRBOOT).")
            ascii8 == "VNDRBOOT" ->
                ImageHeaderCheck(true, false, "Refused: VNDRBOOT image does not match partition '$part'.")
            (isDtbo || isFdt) && part == "dtbo" ->
                ImageHeaderCheck(false, true, "Valid device tree image (${if (isDtbo) "DTBO" else "FDT"}).")
            isDtbo || isFdt ->
                ImageHeaderCheck(true, false, "Refused: device tree image does not match partition '$part'.")
            ascii4 == "AVB0" && part in setOf("vbmeta", "vbmeta_system") ->
                ImageHeaderCheck(false, true, "Valid Android Verified Boot metadata (AVB0).")
            ascii4 == "AVB0" ->
                ImageHeaderCheck(true, false, "Refused: VBMeta image (AVB0) does not match partition '$part'.")
            part in ALLOWED_PARTITIONS ->
                ImageHeaderCheck(true, false, "Refused: unrecognized raw image header for '$part'.")
            else ->
                ImageHeaderCheck(true, false, "Refused: unsupported partition '$part'.")
        }
    }

    suspend fun inspectBootImage(file: File, displayName: String = file.name): BootImageInspection =
        withContext(Dispatchers.IO) {
            if (!file.isFile || file.length() <= 0L) {
                return@withContext BootImageInspection(ok = false, error = "Empty or missing image file.", fileName = displayName)
            }
            val size = file.length()
            val hdr = runCatching {
                val buf = ByteArray(minOf(size, 4096L).toInt())
                file.inputStream().use { inp ->
                    var off = 0
                    while (off < buf.size) {
                        val n = inp.read(buf, off, buf.size - off)
                        if (n <= 0) break
                        off += n
                    }
                    buf.copyOf(off)
                }
            }.getOrElse { exc ->
                return@withContext BootImageInspection(ok = false, error = exc.message ?: "Read failed.", fileName = displayName)
            }

            val ascii8 = if (hdr.size >= 8) String(hdr, 0, 8, Charsets.US_ASCII) else ""
            val ascii4 = if (hdr.size >= 4) String(hdr, 0, 4, Charsets.US_ASCII) else ""
            var format = "Raw / Unknown Image"
            var magic = ""
            var hdrVer: Int? = null
            var pageSize: Int? = null
            var kSize = 0L
            var rSize = 0L
            var dtbSize = 0L
            var osVer = ""
            var secPatch = ""
            var cmdline = ""
            var kernelCompression = ""
            var avbFlags: Long? = null
            var avbSummary = ""

            when {
                ascii8 == "ANDROID!" -> {
                    magic = "ANDROID!"
                    val ver = u32Le(hdr, 40).toInt().takeIf { it in 0..4 }
                    hdrVer = ver
                    kSize = u32Le(hdr, 8)
                    if ((ver ?: 0) >= 3) {
                        rSize = u32Le(hdr, 12)
                        val (ov, sp) = decodeOs(u32Le(hdr, 16))
                        osVer = ov
                        secPatch = sp
                        pageSize = 4096
                        cmdline = cstr(hdr, 44, 1536)
                    } else {
                        rSize = u32Le(hdr, 16)
                        pageSize = u32Le(hdr, 36).toInt().takeIf { it in 512..65536 }
                        val (ov, sp) = decodeOs(u32Le(hdr, 44))
                        osVer = ov
                        secPatch = sp
                        cmdline = listOf(cstr(hdr, 64, 512), cstr(hdr, 608, 1024))
                            .filter { it.isNotEmpty() }.joinToString(" ")
                        if (ver == 2) dtbSize = u32Le(hdr, 1648)
                    }
                    format = if (kSize == 0L && rSize > 0L) "Android Init Boot Image" else "Android Boot Image"
                    if (kSize > 0L) {
                        val kOff = (pageSize ?: 4096).toLong()
                        if (kOff + 4L <= size) {
                            val kHdr = runCatching {
                                RandomAccessFile(file, "r").use { raf ->
                                    raf.seek(kOff)
                                    val b = ByteArray(64)
                                    val n = raf.read(b)
                                    if (n > 0) b.copyOf(n) else ByteArray(0)
                                }
                            }.getOrDefault(ByteArray(0))
                            kernelCompression = detectKernelCompression(kHdr)
                        }
                    } else if (rSize > 0L) {
                        kernelCompression = "None (Ramdisk-only)"
                    }
                }
                ascii8 == "VNDRBOOT" -> {
                    magic = "VNDRBOOT"
                    format = "Android Vendor Boot Image"
                    hdrVer = u32Le(hdr, 8).toInt().takeIf { it in 0..4 }
                    pageSize = u32Le(hdr, 12).toInt().takeIf { it in 512..65536 }
                    rSize = u32Le(hdr, 24)
                    cmdline = cstr(hdr, 28, 2048)
                    dtbSize = u32Le(hdr, 2100)
                }
                ascii4 == "AVB0" -> {
                    magic = "AVB0"
                    format = "Android Verified Boot (VBMeta)"
                    if (hdr.size >= 124) {
                        val fl = u32Be(hdr, 120)
                        avbFlags = fl
                        avbSummary = when (fl) {
                            0L -> "Enforcing (flags=0)"
                            1L -> "Hashtree Disabled (flags=1)"
                            2L -> "Verification Disabled (flags=2)"
                            3L -> "Verification + Hashtree Disabled (flags=3)"
                            else -> "Custom AVB flags=$fl"
                        }
                    }
                }
                startsWithBytes(hdr, 0xD7, 0xB7, 0xAB, 0x1E) -> {
                    magic = "DTBO"
                    format = "Android DTBO Partition Image"
                }
                startsWithBytes(hdr, 0xD0, 0x0D, 0xFE, 0xED) -> {
                    magic = "FDT"
                    format = "Flattened Device Tree (DTB/DTBO)"
                }
                else -> {
                    val quick = inspectPartitionImageHeaderBytes(hdr, "boot")
                    if (quick.blocked) format = quick.summary
                }
            }

            val patchNeedles = listOf(
                "SukiSU" to listOf("sukisu", "SukiSU"),
                "KernelSU" to listOf("kernelsu", "KernelSU", "ksud"),
                "SUSFS" to listOf("susfs", "SUSFS"),
                "Magisk" to listOf("magiskinit", ".backup/.magisk"),
                "APatch" to listOf("KP1158", "apatch", "APatch"),
            ).map { (label, tokens) -> label to tokens.map { it.toByteArray(Charsets.US_ASCII) } }

            val linuxPrefix = "Linux version ".toByteArray(Charsets.US_ASCII)
            var sha = ""
            var hasFooter = false
            var banner = ""
            val detected = mutableListOf<String>()

            runCatching {
                val scanLimit = 64L * 1024L * 1024L
                val overlapSize = 256
                val md = MessageDigest.getInstance("SHA-256")
                val chunk = ByteArray(65536)
                val window = ByteArray(65536 + overlapSize)
                var overlapLen = 0
                val tail64 = ByteArray(64)
                var tailLen = 0
                var totalRead = 0L

                file.inputStream().use { inp ->
                    while (true) {
                        val n = inp.read(chunk)
                        if (n <= 0) break
                        md.update(chunk, 0, n)
                        if (n >= 64) {
                            System.arraycopy(chunk, n - 64, tail64, 0, 64)
                            tailLen = 64
                        } else {
                            val combined = tailLen + n
                            val dropOld = (combined - 64).coerceAtLeast(0)
                            val keepOld = (tailLen - dropOld).coerceAtLeast(0)
                            if (keepOld > 0 && dropOld > 0) System.arraycopy(tail64, dropOld, tail64, 0, keepOld)
                            System.arraycopy(chunk, 0, tail64, keepOld, n)
                            tailLen = minOf(64, combined)
                        }
                        if (totalRead < scanLimit) {
                            System.arraycopy(chunk, 0, window, overlapLen, n)
                            val winLen = overlapLen + n
                            if (banner.isEmpty()) banner = extractLinuxBanner(window, winLen, linuxPrefix).orEmpty()
                            for ((label, needles) in patchNeedles) {
                                if (label !in detected && needles.any { indexOfBytes(window, winLen, it) >= 0 }) {
                                    detected += label
                                }
                            }
                            overlapLen = minOf(overlapSize, winLen)
                            if (overlapLen > 0) System.arraycopy(window, winLen - overlapLen, window, 0, overlapLen)
                        }
                        totalRead += n.toLong()
                    }
                }
                sha = md.digest().joinToString("") { "%02x".format(it) }
                hasFooter = tailLen == 64 && String(tail64, 0, 4, Charsets.US_ASCII) == "AVBf"
            }

            BootImageInspection(
                ok = true,
                fileName = displayName,
                fileSizeBytes = size,
                sha256 = sha,
                format = format,
                magic = magic,
                headerVersion = hdrVer,
                pageSize = pageSize,
                kernelSize = kSize,
                ramdiskSize = rSize,
                dtbSize = dtbSize,
                osVersion = osVer,
                securityPatch = secPatch,
                cmdline = cmdline,
                kernelCompression = kernelCompression,
                kernelVersionBanner = banner,
                hasAvbFooter = hasFooter,
                avbFlags = avbFlags,
                avbFlagsSummary = avbSummary,
                detectedPatches = detected,
            )
        }

    suspend fun probeSlotPartitions(hasRoot: Boolean, activeSlot: String): SlotSnapshot =
        withContext(Dispatchers.IO) {
            if (!hasRoot) {
                return@withContext SlotSnapshot(
                    activeSlot = activeSlot,
                    isAbDevice = activeSlot == "_a" || activeSlot == "_b",
                )
            }
            val script = """
                DIRS="/dev/block/bootdevice/by-name /dev/block/by-name /dev/block/platform/soc/1d84000.ufshc/by-name"
                for d in /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name; do
                  [ -d "${'$'}d" ] && DIRS="${'$'}DIRS ${'$'}d"
                done
                for p in boot init_boot vendor_boot vendor_kernel_boot recovery dtbo vbmeta vbmeta_system; do
                  found_slotted=0
                  for s in _a _b; do
                    for dir in ${'$'}DIRS; do
                      f="${'$'}dir/${'$'}p${'$'}s"
                      if [ -e "${'$'}f" ]; then
                        sz="${'$'}(blockdev --getsize64 "${'$'}f" 2>/dev/null || echo 0)"
                        echo "PART|${'$'}s|${'$'}p|${'$'}f|${'$'}{sz:-0}|1"
                        found_slotted=1
                        break
                      fi
                    done
                  done
                  if [ "${'$'}found_slotted" -eq 0 ]; then
                    for dir in ${'$'}DIRS; do
                      f="${'$'}dir/${'$'}p"
                      if [ -e "${'$'}f" ]; then
                        sz="${'$'}(blockdev --getsize64 "${'$'}f" 2>/dev/null || echo 0)"
                        echo "PART||${'$'}p|${'$'}f|${'$'}{sz:-0}|0"
                        break
                      fi
                    done
                  fi
                done
                BC=""
                for c in /system/bin/bootctl /vendor/bin/bootctl /system_ext/bin/bootctl; do
                  [ -x "${'$'}c" ] && BC="${'$'}c" && break
                done
                [ -z "${'$'}BC" ] && command -v bootctl >/dev/null 2>&1 && BC="bootctl"
                if [ -n "${'$'}BC" ]; then
                  NS="${'$'}("${'$'}BC" get-number-slots 2>/dev/null | head -n1 | tr -dc '0-9')"
                  if [ "${'$'}{NS:-0}" -ge 2 ]; then
                    NI="${'$'}("${'$'}BC" get-active-boot-slot 2>/dev/null | head -n1 | tr -dc '0-9')"
                    [ -z "${'$'}NI" ] && NI="${'$'}("${'$'}BC" get-current-slot 2>/dev/null | head -n1 | tr -dc '0-9')"
                    NSUF=""
                    [ "${'$'}NI" = "0" ] && NSUF="_a"
                    [ "${'$'}NI" = "1" ] && NSUF="_b"
                    echo "BOOTCTL|1|${'$'}NSUF"
                    for idx in 0 1; do
                      suf="_a"; [ "${'$'}idx" = "1" ] && suf="_b"
                      "${'$'}BC" is-slot-bootable "${'$'}idx" >/dev/null 2>&1 && b=1 || b=0
                      "${'$'}BC" is-slot-marked-successful "${'$'}idx" >/dev/null 2>&1 && s=1 || s=0
                      a=0; [ "${'$'}NI" = "${'$'}idx" ] && a=1
                      echo "SLOT_META|${'$'}suf|${'$'}b|${'$'}s|${'$'}a"
                    done
                  else
                    echo "BOOTCTL|0|"
                  fi
                else
                  echo "BOOTCTL|0|"
                fi
            """.trimIndent()
            parseSlotPartitions(RootShell.runCapture(script, timeoutSeconds = 15L), activeSlot)
        }

    fun parseSlotPartitions(lines: List<String>, activeSlot: String): SlotSnapshot {
        val slotA = mutableListOf<SlotPartitionInfo>()
        val slotB = mutableListOf<SlotPartitionInfo>()
        val common = mutableListOf<SlotPartitionInfo>()
        val seenA = mutableSetOf<String>()
        val seenB = mutableSetOf<String>()
        val seenCommon = mutableSetOf<String>()
        var bootctlAvailable = false
        var nextBootSlot = ""
        var slotAStatus: SlotBootStatus? = null
        var slotBStatus: SlotBootStatus? = null

        for (line in lines) {
            when {
                line.startsWith("BOOTCTL|") -> {
                    val parts = line.split('|')
                    if (parts.getOrNull(1)?.trim() == "1") {
                        bootctlAvailable = true
                        val next = parts.getOrNull(2)?.trim().orEmpty()
                        if (next == "_a" || next == "_b") nextBootSlot = next
                    }
                }
                line.startsWith("SLOT_META|") -> {
                    val parts = line.split('|')
                    val slot = parts.getOrNull(1)?.trim().orEmpty()
                    if (slot == "_a" || slot == "_b") {
                        val status = SlotBootStatus(
                            slot = slot,
                            bootable = when (parts.getOrNull(2)?.trim()) {
                                "1" -> true
                                "0" -> false
                                else -> null
                            },
                            successful = when (parts.getOrNull(3)?.trim()) {
                                "1" -> true
                                "0" -> false
                                else -> null
                            },
                            activeForNextBoot = parts.getOrNull(4)?.trim() == "1",
                        )
                        if (status.activeForNextBoot && nextBootSlot.isEmpty()) nextBootSlot = slot
                        if (slot == "_a") slotAStatus = status else slotBStatus = status
                    }
                }
                line.startsWith("PART|") -> {
                    val parts = line.split('|')
                    if (parts.size < 5) continue
                    val slot = parts[1].trim()
                    val name = parts[2].trim()
                    val path = parts[3].trim()
                    val size = parts[4].trim().toLongOrNull() ?: 0L
                    if (name.isEmpty() || path.isEmpty()) continue
                    val info = SlotPartitionInfo(name, path, size)
                    when {
                        slot == "_a" && seenA.add(name) -> slotA += info
                        slot == "_b" && seenB.add(name) -> slotB += info
                        slot.isEmpty() && seenCommon.add(name) -> common += info
                    }
                }
            }
        }
        val isAb = activeSlot == "_a" || activeSlot == "_b" || (slotA.isNotEmpty() && slotB.isNotEmpty())
        return SlotSnapshot(
            activeSlot = activeSlot,
            isAbDevice = isAb,
            slotAPartitions = slotA,
            slotBPartitions = slotB,
            commonPartitions = common,
            bootctlAvailable = bootctlAvailable && isAb,
            nextBootSlot = nextBootSlot,
            slotAStatus = slotAStatus,
            slotBStatus = slotBStatus,
        )
    }

    fun buildSetActiveBootSlotScript(slotSuffix: String): String? {
        val cleanSlot = slotSuffix.trim()
        val idx = when (cleanSlot) {
            "_a" -> "0"
            "_b" -> "1"
            else -> return null
        }
        return """
            BC=""
            for c in /system/bin/bootctl /vendor/bin/bootctl /system_ext/bin/bootctl; do
              [ -x "${'$'}c" ] && BC="${'$'}c" && break
            done
            [ -z "${'$'}BC" ] && command -v bootctl >/dev/null 2>&1 && BC="bootctl"
            if [ -z "${'$'}BC" ]; then
              echo "! bootctl binary not found on this device."
              exit 127
            fi
            if ! "${'$'}BC" is-slot-bootable $idx >/dev/null 2>&1; then
              echo "! Refused: slot $cleanSlot is marked unbootable."
              exit 1
            fi
            if ! "${'$'}BC" set-active-boot-slot $idx 2>&1; then
              echo "! bootctl set-active-boot-slot $idx failed."
              exit 1
            fi
            VER="${'$'}("${'$'}BC" get-active-boot-slot 2>/dev/null | head -n1 | tr -dc '0-9')"
            if [ -n "${'$'}VER" ] && [ "${'$'}VER" != "$idx" ]; then
              echo "! Verification failed: boot HAL still reports slot ${'$'}VER."
              exit 1
            fi
            echo "Active boot slot switched to $cleanSlot (applies on next reboot)."
        """.trimIndent()
    }

    suspend fun setActiveBootSlot(slotSuffix: String, onLine: (String) -> Unit): Int =
        withContext(Dispatchers.IO) {
            val script = buildSetActiveBootSlotScript(slotSuffix) ?: run {
                onLine("! Refused invalid A/B slot '$slotSuffix'. Expected _a or _b.")
                return@withContext 2
            }
            RootShell.runStreaming(script, onLine, timeoutSeconds = 15L)
        }

    suspend fun listBackups(codename: String): List<BackupEntry> = withContext(Dispatchers.IO) {
        val safeDev = sanitizeCodename(codename)
        val script = """
            for base in /data/media/0 /sdcard /storage/emulated/0; do
              dir="${'$'}{base}/${safeDev}-kernel-backup"
              if [ -d "${'$'}dir" ]; then
                for f in "${'$'}dir"/restore-kernel-*.zip "${'$'}dir"/*.img; do
                  [ -f "${'$'}f" ] || continue
                  sz="${'$'}(wc -c < "${'$'}f" 2>/dev/null | tr -d '[:space:]')"
                  mt="${'$'}(stat -c '%Y' "${'$'}f" 2>/dev/null || echo 0)"
                  printf '%s\t%s\t%s\n' "${'$'}f" "${'$'}{sz:-0}" "${'$'}{mt:-0}"
                done
                break
              fi
            done
        """.trimIndent()
        RootShell.runCapture(script, timeoutSeconds = 12L).mapNotNull { line ->
            val parts = line.split('\t')
            if (parts.size < 3) return@mapNotNull null
            val path = parts[0].trim()
            if (path.isEmpty()) return@mapNotNull null
            val name = File(path).name
            val isZip = name.endsWith(".zip", ignoreCase = true)
            val guessedPart = if (!isZip) {
                ALLOWED_PARTITIONS.sortedByDescending { it.length }
                    .firstOrNull { name.startsWith("$it-", ignoreCase = true) || name.equals("$it.img", ignoreCase = true) }
                    .orEmpty()
            } else ""
            BackupEntry(
                name = name,
                path = path,
                sizeBytes = parts[1].trim().toLongOrNull() ?: 0L,
                lastModifiedMs = (parts[2].trim().toLongOrNull() ?: 0L) * 1000L,
                isZip = isZip,
                guessedPartition = guessedPart,
            )
        }.sortedByDescending { it.lastModifiedMs }
    }

    fun buildBackupPartitionScript(
        cleanSlot: String,
        part: String,
        destPath: String,
        allowUnslottedFallback: Boolean = false,
    ): String {
        val tmpPath = "$destPath.tmp"
        val candidateExpr = when {
            cleanSlot.isNotEmpty() && !allowUnslottedFallback -> "\"${'$'}PART_SLOTTED\""
            cleanSlot.isNotEmpty() -> "\"${'$'}PART_SLOTTED\" \"${'$'}PART_BASE\""
            else -> "\"${'$'}PART_BASE\""
        }
        return """
            set -e
            PART_BASE=${RootShell.shellQuote(part)}
            PART_SLOTTED=${RootShell.shellQuote("$part$cleanSlot")}
            DEST=${RootShell.shellQuote(destPath)}
            TMP=${RootShell.shellQuote(tmpPath)}
            cleanup_tmp() { rm -f "${'$'}TMP" 2>/dev/null || true; }
            trap cleanup_tmp EXIT
            mkdir -p "$(dirname "${'$'}DEST")"
            SRC=""
            for candidate in $candidateExpr; do
              for dir in /dev/block/bootdevice/by-name /dev/block/by-name /dev/block/platform/soc/1d84000.ufshc/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name; do
                if [ -e "${'$'}dir/${'$'}candidate" ]; then
                  SRC="${'$'}dir/${'$'}candidate"
                  break 2
                fi
              done
            done
            [ -n "${'$'}SRC" ] || { echo "! Partition not found: ${'$'}PART_SLOTTED"; exit 2; }
            echo "Backing up ${'$'}SRC -> ${'$'}DEST"
            EXPECTED_SZ="${'$'}(blockdev --getsize64 "${'$'}SRC" 2>/dev/null || echo 0)"
            case "${'$'}EXPECTED_SZ" in ''|*[!0-9]*) EXPECTED_SZ=0 ;; esac
            rm -f "${'$'}TMP"
            dd if="${'$'}SRC" of="${'$'}TMP" bs=1048576 2>&1
            sync
            ACTUAL_SZ="${'$'}(stat -c '%s' "${'$'}TMP" 2>/dev/null || wc -c < "${'$'}TMP" 2>/dev/null | tr -d '[:space:]' || echo 0)"
            case "${'$'}ACTUAL_SZ" in ''|*[!0-9]*) ACTUAL_SZ=0 ;; esac
            if [ "${'$'}EXPECTED_SZ" -gt 0 ] && [ "${'$'}ACTUAL_SZ" != "${'$'}EXPECTED_SZ" ]; then
              echo "! Backup size mismatch: expected=${'$'}EXPECTED_SZ actual=${'$'}ACTUAL_SZ"
              exit 5
            fi
            mv -f "${'$'}TMP" "${'$'}DEST"
            echo "Saved ${'$'}DEST (${'$'}ACTUAL_SZ B)"
        """.trimIndent()
    }

    suspend fun backupPartitions(
        codename: String,
        slotSuffix: String,
        partitions: List<String>,
        filePrefix: String,
        onLine: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val cleanSlot = normalizeSlotSuffix(slotSuffix) ?: run {
            onLine("! Refused invalid slot suffix: $slotSuffix")
            return@withContext 2
        }
        val safeDev = sanitizeCodename(codename)
        val safePrefix = sanitizeBackupFilePrefix(filePrefix)
        // Match listBackups() storage search order so --mount-master writes where restore scans.
        val baseDir = RootShell.runCapture(
            "for b in /data/media/0 /sdcard /storage/emulated/0; do [ -d \"\$b\" ] && { echo \"\$b\"; break; }; done",
            timeoutSeconds = 6L,
        ).firstOrNull()?.trim()?.takeIf { it.startsWith("/") } ?: "/sdcard"
        val destDir = "$baseDir/${safeDev}-kernel-backup"
        var failed = 0
        var succeeded = 0
        for (raw in partitions) {
            val part = raw.trim().lowercase(Locale.US)
            if (part !in ALLOWED_PARTITIONS) continue
            val destPath = "$destDir/${part}-${safePrefix}.img"
            val rc = RootShell.runStreaming(
                buildBackupPartitionScript(cleanSlot, part, destPath, allowUnslottedFallback = true),
                onLine = onLine,
                timeoutSeconds = 180L,
            )
            if (rc == 0) succeeded++ else failed++
        }
        if (succeeded == 0) 1 else if (failed > 0) 1 else 0
    }

    fun buildAnyKernelFlashScript(zipPath: String, expectedSha256: String? = null): String {
        val cleanSha = expectedSha256?.trim()?.lowercase(Locale.US)?.takeIf { SHA256_HEX_RE.matches(it) }.orEmpty()
        return """
            set -e
            export PATH="/data/adb/ksu/bin:/data/adb/magisk:/data/adb/ap/bin:${'$'}PATH"
            ZIP_PATH=${RootShell.shellQuote(zipPath)}
            EXPECTED_SHA=${RootShell.shellQuote(cleanSha)}
            [ -f "${'$'}ZIP_PATH" ] && [ ! -L "${'$'}ZIP_PATH" ] || { echo "! ZIP missing or symlink blocked: ${'$'}ZIP_PATH"; exit 2; }
            STAGING_ROOT="$STAGING_ROOT"
            mkdir -p "${'$'}STAGING_ROOT"
            chmod 0700 "${'$'}STAGING_ROOT" 2>/dev/null || true
            if command -v mktemp >/dev/null 2>&1; then
              WORK="${'$'}(mktemp -d "${'$'}STAGING_ROOT/bootkit-ak3-XXXXXX")"
            else
              WORK="${'$'}STAGING_ROOT/bootkit-ak3-${'$'}${'$'}"
              rm -rf "${'$'}WORK" 2>/dev/null || true
              mkdir -m 0700 "${'$'}WORK"
            fi
            chmod 0700 "${'$'}WORK" 2>/dev/null || true
            cleanup() {
              rm -rf "${'$'}WORK" 2>/dev/null || true
              rmdir "${'$'}STAGING_ROOT" "/data/adb/bootkit" 2>/dev/null || true
              rmdir "/data/adb/kaku/tmp" "/data/adb/kaku" 2>/dev/null || true
            }
            trap cleanup EXIT
            TARGET_ZIP="${'$'}WORK/target.zip"
            cp -Pf "${'$'}ZIP_PATH" "${'$'}TARGET_ZIP" 2>/dev/null || { echo "! Failed to stage ZIP."; exit 2; }
            [ -f "${'$'}TARGET_ZIP" ] && [ ! -L "${'$'}TARGET_ZIP" ] || { echo "! ZIP became a symlink during staging."; exit 2; }
            chmod 0600 "${'$'}TARGET_ZIP" 2>/dev/null || true
            if [ -n "${'$'}EXPECTED_SHA" ]; then
              command -v sha256sum >/dev/null 2>&1 || { echo "! sha256sum unavailable; cannot verify staged ZIP."; exit 3; }
              ACTUAL_SHA="${'$'}(sha256sum "${'$'}TARGET_ZIP" 2>/dev/null | cut -d ' ' -f 1 | tr 'A-F' 'a-f')"
              [ "${'$'}ACTUAL_SHA" = "${'$'}EXPECTED_SHA" ] || { echo "! SHA-256 mismatch (expected=${'$'}EXPECTED_SHA actual=${'$'}ACTUAL_SHA)."; exit 4; }
              echo "SHA-256 verified: ${'$'}ACTUAL_SHA"
            fi
            if command -v unzip >/dev/null 2>&1; then
              if ! unzip -h 2>&1 | grep -qi "BusyBox"; then
                unzip -tq "${'$'}TARGET_ZIP" >/dev/null 2>&1 || { echo "! Corrupt ZIP archive."; exit 3; }
              else
                unzip -t "${'$'}TARGET_ZIP" >/dev/null 2>&1 || { echo "! Corrupt ZIP archive."; exit 3; }
              fi
              unzip -oq "${'$'}TARGET_ZIP" "META-INF/com/google/android/update-binary" -d "${'$'}WORK"
            elif command -v busybox >/dev/null 2>&1; then
              busybox unzip -t "${'$'}TARGET_ZIP" >/dev/null 2>&1 || { echo "! Corrupt ZIP archive."; exit 3; }
              busybox unzip -oq "${'$'}TARGET_ZIP" "META-INF/com/google/android/update-binary" -d "${'$'}WORK"
            else
              echo "! Neither unzip nor busybox found in root PATH."
              exit 3
            fi
            BIN="${'$'}WORK/META-INF/com/google/android/update-binary"
            [ -s "${'$'}BIN" ] || { echo "! Missing META-INF/com/google/android/update-binary."; exit 3; }
            BIN_MAGIC=""
            if command -v od >/dev/null 2>&1; then
              BIN_MAGIC="${'$'}(od -An -tx1 -N4 "${'$'}BIN" 2>/dev/null | tr -d ' \r\n')"
            elif command -v hexdump >/dev/null 2>&1; then
              BIN_MAGIC="${'$'}(hexdump -n 4 -ve '1/1 "%02x"' "${'$'}BIN" 2>/dev/null)"
            fi
            case "${'$'}BIN_MAGIC" in
              7f454c46*) echo "! Refused: update-binary is an ELF binary."; exit 3 ;;
            esac
            chmod 0755 "${'$'}BIN"
            export BOOTMODE=true
            # Pass OUTFD=3 via command-level dup so ui_print stays isolated from $(...) and >/dev/null.
            sh "${'$'}BIN" 3 3 "${'$'}TARGET_ZIP" 3>&1 2>&1
        """.trimIndent()
    }

    suspend fun flashAnyKernelZip(
        zipPath: String,
        expectedSha256: String? = null,
        onLine: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        if (!expectedSha256.isNullOrBlank() && !SHA256_HEX_RE.matches(expectedSha256.trim().lowercase(Locale.US))) {
            onLine("! Refused: expected SHA-256 must be 64 hex chars.")
            return@withContext 2
        }
        val zipFile = File(zipPath)
        if (zipFile.isFile && zipFile.canRead()) {
            val err = validateAnyKernelZipIntegrity(zipFile)
            if (err != null) {
                onLine(err)
                return@withContext 3
            }
        }
        RootShell.runStreaming(buildAnyKernelFlashScript(zipPath, expectedSha256), onLine, timeoutSeconds = 240L)
    }

    internal fun validateAnyKernelZipIntegrity(zipFile: File): String? {
        return try {
            ZipFile(zipFile).use { zf ->
                val ub = zf.getEntry("META-INF/com/google/android/update-binary")
                    ?: return "! Missing META-INF/com/google/android/update-binary in ZIP."
                if (ub.isDirectory || ub.size == 0L) return "! Invalid or empty update-binary in ZIP."
                val buf = ByteArray(16 * 1024)
                val entries = zf.entries()
                var count = 0
                var total = 0L
                while (entries.hasMoreElements()) {
                    count++
                    if (count > MAX_AK3_ZIP_ENTRIES) return "! Refused ZIP: exceeded entry count limit ($MAX_AK3_ZIP_ENTRIES)."
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    zf.getInputStream(entry).use { inp ->
                        while (true) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            total += n
                            if (total > MAX_AK3_UNCOMPRESSED_BYTES) {
                                return "! Refused ZIP: uncompressed size exceeded safety limit."
                            }
                        }
                    }
                }
                null
            }
        } catch (e: ZipException) {
            "! Corrupt ZIP archive: ${e.message ?: "invalid zip"}"
        } catch (e: IOException) {
            "! ZIP check failed: ${e.message ?: "I/O error"}"
        }
    }

    fun buildFlashPartitionScript(
        cleanSlot: String,
        part: String,
        srcPath: String,
        imgBytes: Long,
        expectedSha: String,
        allowUnslottedFallback: Boolean = false,
    ): String {
        val candidateExpr = when {
            cleanSlot.isNotEmpty() && !allowUnslottedFallback -> "\"${'$'}PART_SLOTTED\""
            cleanSlot.isNotEmpty() -> "\"${'$'}PART_SLOTTED\" \"${'$'}PART_BASE\""
            else -> "\"${'$'}PART_BASE\""
        }
        return """
            set -e
            export PATH="/system/bin:/system/xbin:/vendor/bin:/sbin:/data/adb/ksu/bin:/data/adb/magisk:/data/adb/ap/bin:${'$'}PATH"
            PART_BASE=${RootShell.shellQuote(part)}
            PART_SLOTTED=${RootShell.shellQuote("$part$cleanSlot")}
            SRC_IMG=${RootShell.shellQuote(srcPath)}
            SRC_SIZE=$imgBytes
            EXPECTED_SHA=${RootShell.shellQuote(expectedSha)}
            [ -f "${'$'}SRC_IMG" ] && [ ! -L "${'$'}SRC_IMG" ] && [ "${'$'}SRC_SIZE" -gt 0 ] || { echo "! Source image missing, empty, or symlink blocked."; exit 2; }
            command -v sha256sum >/dev/null 2>&1 || { echo "! sha256sum missing in root PATH; aborting."; exit 5; }
            DST=""
            for candidate in $candidateExpr; do
              for dir in /dev/block/bootdevice/by-name /dev/block/by-name /dev/block/platform/*/by-name /dev/block/platform/*/*/by-name; do
                if [ -b "${'$'}dir/${'$'}candidate" ]; then
                  DST="${'$'}dir/${'$'}candidate"
                  break 2
                fi
              done
            done
            [ -n "${'$'}DST" ] && [ -b "${'$'}DST" ] || { echo "! Target block device not found: ${'$'}PART_SLOTTED"; exit 2; }
            CAP="${'$'}(blockdev --getsize64 "${'$'}DST" 2>/dev/null || echo 0)"
            case "${'$'}CAP" in ''|*[!0-9]*) CAP=0 ;; esac
            if [ "${'$'}CAP" -le 0 ]; then echo "! Cannot read partition capacity for ${'$'}DST."; exit 3; fi
            if [ "${'$'}SRC_SIZE" -gt "${'$'}CAP" ]; then echo "! Image (${'$'}SRC_SIZE B) exceeds partition capacity (${'$'}CAP B)."; exit 3; fi
            STAGING_ROOT="$STAGING_ROOT"
            mkdir -p "${'$'}STAGING_ROOT"
            chmod 0700 "${'$'}STAGING_ROOT" 2>/dev/null || :
            if command -v mktemp >/dev/null 2>&1; then
              WORK="${'$'}(mktemp -d "${'$'}STAGING_ROOT/bootkit-part-XXXXXX")"
            else
              WORK="${'$'}STAGING_ROOT/bootkit-part-${'$'}${'$'}"
              rm -rf "${'$'}WORK" 2>/dev/null || :
              mkdir -m 0700 "${'$'}WORK"
            fi
            chmod 0700 "${'$'}WORK" 2>/dev/null || :
            cleanup() {
              rm -rf "${'$'}WORK" 2>/dev/null || :
              rmdir "${'$'}STAGING_ROOT" "/data/adb/bootkit" 2>/dev/null || :
              rmdir "/data/adb/kaku/tmp" "/data/adb/kaku" 2>/dev/null || :
            }
            trap cleanup EXIT
            STAGED="${'$'}WORK/image.img"
            cp -Pf "${'$'}SRC_IMG" "${'$'}STAGED" 2>/dev/null || { echo "! Failed to stage image."; exit 2; }
            [ -f "${'$'}STAGED" ] && [ ! -L "${'$'}STAGED" ] || { echo "! Source image became a symlink during staging."; exit 2; }
            chmod 0600 "${'$'}STAGED" 2>/dev/null || :
            STAGED_SHA="${'$'}(sha256sum "${'$'}STAGED" 2>/dev/null | cut -d ' ' -f 1 | tr 'A-F' 'a-f')"
            if [ -z "${'$'}STAGED_SHA" ] || [ "${'$'}STAGED_SHA" != "${'$'}EXPECTED_SHA" ]; then
              echo "! Staged image SHA-256 mismatch (expected=${'$'}EXPECTED_SHA actual=${'$'}{STAGED_SHA:-empty})."
              exit 5
            fi
            printf 'Flashing %s B -> %s\n' "${'$'}SRC_SIZE" "${'$'}DST"
            dd if="${'$'}STAGED" of="${'$'}DST" bs=1048576 2>&1 || { echo "! Partition write failed."; exit 6; }
            if [ "${'$'}CAP" -gt "${'$'}SRC_SIZE" ]; then
              echo "Zero-filling trailing partition bytes..."
              NEXT_OFF="${'$'}SRC_SIZE"
              REM_HEAD=${'$'}((SRC_SIZE % 4096))
              if [ "${'$'}REM_HEAD" -ne 0 ]; then
                PAD=${'$'}((4096 - REM_HEAD))
                TAIL_MAX=${'$'}((CAP - SRC_SIZE))
                [ "${'$'}PAD" -gt "${'$'}TAIL_MAX" ] && PAD="${'$'}TAIL_MAX"
                dd if=/dev/zero of="${'$'}DST" bs=1 seek="${'$'}SRC_SIZE" count="${'$'}PAD" 2>&1 || { echo "! Trailing zero-fill failed."; exit 6; }
                NEXT_OFF=${'$'}((SRC_SIZE + PAD))
              fi
              if [ "${'$'}CAP" -gt "${'$'}NEXT_OFF" ]; then
                SEEK_BLK=${'$'}((NEXT_OFF / 4096))
                REM_BLK=${'$'}(((CAP - NEXT_OFF) / 4096))
                if [ "${'$'}REM_BLK" -gt 0 ]; then
                  dd if=/dev/zero of="${'$'}DST" bs=4096 seek="${'$'}SEEK_BLK" count="${'$'}REM_BLK" 2>&1 || { echo "! Trailing zero-fill failed."; exit 6; }
                fi
                TAIL_REM=${'$'}(((CAP - NEXT_OFF) % 4096))
                if [ "${'$'}TAIL_REM" -gt 0 ]; then
                  TAIL_OFF=${'$'}((NEXT_OFF + REM_BLK * 4096))
                  dd if=/dev/zero of="${'$'}DST" bs=1 seek="${'$'}TAIL_OFF" count="${'$'}TAIL_REM" 2>&1 || { echo "! Trailing zero-fill failed."; exit 6; }
                fi
              fi
            fi
            sync
            if command -v blockdev >/dev/null 2>&1; then blockdev --flushbufs "${'$'}DST" >/dev/null 2>&1 || :; fi
            echo "Verifying flashed bytes via SHA-256 read-back..."
            if head -c 1 /dev/zero >/dev/null 2>&1; then
              READ_SHA="${'$'}(head -c "${'$'}SRC_SIZE" "${'$'}DST" 2>/dev/null | sha256sum | cut -d ' ' -f 1 | tr 'A-F' 'a-f')"
            else
              FULL_4K=${'$'}((SRC_SIZE / 4096))
              TAIL_B=${'$'}((SRC_SIZE % 4096))
              READ_SHA="${'$'}({ [ "${'$'}FULL_4K" -gt 0 ] && dd if="${'$'}DST" bs=4096 count="${'$'}FULL_4K" 2>/dev/null; [ "${'$'}TAIL_B" -gt 0 ] && dd if="${'$'}DST" bs=1 skip=${'$'}((FULL_4K * 4096)) count="${'$'}TAIL_B" 2>/dev/null; } | sha256sum | cut -d ' ' -f 1 | tr 'A-F' 'a-f')"
            fi
            if [ -z "${'$'}READ_SHA" ] || [ "${'$'}READ_SHA" != "${'$'}EXPECTED_SHA" ]; then
              echo "! SHA-256 read-back mismatch (expected=${'$'}EXPECTED_SHA actual=${'$'}{READ_SHA:-empty})."
              exit 5
            fi
            echo "SHA-256 verified: ${'$'}READ_SHA"
            echo "Partition ${'$'}DST flashed and verified."
        """.trimIndent()
    }

    suspend fun flashPartitionImage(
        slotSuffix: String,
        partition: String,
        imgFile: File,
        expectedMaxBytes: Long = 0L,
        allowUnslottedFallback: Boolean = false,
        onLine: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val part = partition.trim().lowercase(Locale.US)
        if (part !in ALLOWED_PARTITIONS) {
            onLine("! Refused unsupported partition: $partition")
            return@withContext 2
        }
        val cleanSlot = normalizeSlotSuffix(slotSuffix) ?: run {
            onLine("! Refused invalid slot suffix: $slotSuffix")
            return@withContext 2
        }
        if (imgFile.isFile && imgFile.canRead()) {
            val check = inspectPartitionImageHeader(imgFile, part)
            if (check.blocked) {
                onLine("! ${check.summary}")
                return@withContext 4
            }
            val imgBytes = imgFile.length()
            if (expectedMaxBytes > 0L && imgBytes > expectedMaxBytes) {
                onLine("! Image (${ReleaseParser.formatSizeCompact(imgBytes)}) exceeds partition capacity (${ReleaseParser.formatSizeCompact(expectedMaxBytes)}).")
                return@withContext 3
            }
            val expectedSha = runCatching { computeSha256Sync(imgFile) }.getOrDefault("").lowercase(Locale.US)
            if (!SHA256_HEX_RE.matches(expectedSha)) {
                onLine("! Could not compute source image SHA-256.")
                return@withContext 2
            }
            RootShell.runStreaming(
                buildFlashPartitionScript(cleanSlot, part, imgFile.absolutePath, imgBytes, expectedSha, allowUnslottedFallback),
                onLine,
                timeoutSeconds = 180L,
            )
        } else {
            // Root-only backup image path on /sdcard: inspect magic, size, and SHA-256 strictly under root.
            val qPath = RootShell.shellQuote(imgFile.absolutePath)
            val meta = RootShell.runCapture(
                "[ -f $qPath ] && [ ! -L $qPath ] && { HDR=\"\$(od -An -tx1 -N16 $qPath 2>/dev/null | tr -d ' \\r\\n')\"; [ -z \"\$HDR\" ] && command -v hexdump >/dev/null 2>&1 && HDR=\"\$(hexdump -n 16 -ve '1/1 \"%02x\"' $qPath 2>/dev/null)\"; printf '%s|%s|%s\\n' \"\$(wc -c < $qPath | tr -d '[:space:]')\" \"\$(sha256sum $qPath | cut -d ' ' -f 1 | tr 'A-F' 'a-f')\" \"\$HDR\"; }",
                timeoutSeconds = 20L,
            ).firstOrNull().orEmpty().split('|')
            val imgBytes = meta.getOrNull(0)?.toLongOrNull() ?: 0L
            val expectedSha = meta.getOrNull(1).orEmpty().trim().lowercase(Locale.US)
            val hexHdr = meta.getOrNull(2).orEmpty().trim().lowercase(Locale.US)
            if (imgBytes <= 0L || !SHA256_HEX_RE.matches(expectedSha)) {
                onLine("! Image missing or unreadable under root: ${imgFile.name}")
                return@withContext 2
            }
            if (hexHdr.length < 8 || hexHdr.length % 2 != 0) {
                onLine("! Refused: could not read partition image header under root.")
                return@withContext 4
            }
            val hdrBytes = runCatching {
                ByteArray(hexHdr.length / 2) { i -> hexHdr.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
            }.getOrNull() ?: run {
                onLine("! Refused: invalid partition image header hex output.")
                return@withContext 4
            }
            val check = inspectPartitionImageHeaderBytes(hdrBytes, part)
            if (check.blocked) {
                onLine("! ${check.summary}")
                return@withContext 4
            }
            if (expectedMaxBytes > 0L && imgBytes > expectedMaxBytes) {
                onLine("! Image (${ReleaseParser.formatSizeCompact(imgBytes)}) exceeds partition capacity (${ReleaseParser.formatSizeCompact(expectedMaxBytes)}).")
                return@withContext 3
            }
            RootShell.runStreaming(
                buildFlashPartitionScript(cleanSlot, part, imgFile.absolutePath, imgBytes, expectedSha, allowUnslottedFallback),
                onLine,
                timeoutSeconds = 180L,
            )
        }
    }

    suspend fun rebootDevice(target: RebootTarget): Int = withContext(Dispatchers.IO) {
        RootShell.runStreaming(target.shellCommand, {}, timeoutSeconds = 10L)
    }

    private fun readProp(key: String): String = runCatching {
        val proc = ProcessBuilder("getprop", key).redirectErrorStream(true).start()
        val out = proc.inputStream.bufferedReader().readText().trim()
        proc.waitFor()
        out
    }.getOrDefault("")

    private fun u32Le(b: ByteArray, off: Int): Long {
        if (off + 4 > b.size) return 0L
        return (b[off].toLong() and 0xFFL) or
            ((b[off + 1].toLong() and 0xFFL) shl 8) or
            ((b[off + 2].toLong() and 0xFFL) shl 16) or
            ((b[off + 3].toLong() and 0xFFL) shl 24)
    }

    private fun u32Be(b: ByteArray, off: Int): Long {
        if (off + 4 > b.size) return 0L
        return ((b[off].toLong() and 0xFFL) shl 24) or
            ((b[off + 1].toLong() and 0xFFL) shl 16) or
            ((b[off + 2].toLong() and 0xFFL) shl 8) or
            (b[off + 3].toLong() and 0xFFL)
    }

    private fun cstr(b: ByteArray, off: Int, maxLen: Int): String {
        if (off >= b.size) return ""
        val endLimit = minOf(b.size, off + maxLen)
        var end = off
        while (end < endLimit && b[end] != 0.toByte()) end++
        return String(b, off, end - off, Charsets.UTF_8).trim()
    }

    private fun decodeOs(packed: Long): Pair<String, String> {
        if (packed == 0L) return "" to ""
        val osBits = packed ushr 11
        val a = (osBits ushr 14) and 0x7FL
        val b = (osBits ushr 7) and 0x7FL
        val c = osBits and 0x7FL
        val osVer = if (a > 0L) "$a.$b.$c" else ""
        val pBits = packed and 0x7FFL
        val year = 2000L + ((pBits ushr 4) and 0x7FL)
        val month = pBits and 0x0FL
        val patch = if (month in 1L..12L) String.format(Locale.US, "%04d-%02d", year, month) else ""
        return osVer to patch
    }

    private fun startsWithBytes(buf: ByteArray, vararg pattern: Int): Boolean {
        if (buf.size < pattern.size) return false
        return pattern.indices.all { (buf[it].toInt() and 0xFF) == pattern[it] }
    }

    private fun detectKernelCompression(kHdr: ByteArray): String = when {
        kHdr.size >= 60 && String(kHdr, 56, 4, Charsets.US_ASCII) == "ARMd" -> "Uncompressed ARM64 Image"
        startsWithBytes(kHdr, 0x1F, 0x8B) -> "GZIP"
        startsWithBytes(kHdr, 0x02, 0x21, 0x4C, 0x18) -> "LZ4 Legacy"
        startsWithBytes(kHdr, 0x04, 0x22, 0x4D, 0x18) -> "LZ4 Frame"
        startsWithBytes(kHdr, 0xFD, 0x37, 0x7A, 0x58, 0x5A, 0x00) -> "XZ"
        startsWithBytes(kHdr, 0x28, 0xB5, 0x2F, 0xFD) -> "ZSTD"
        startsWithBytes(kHdr, 0x42, 0x5A, 0x68) -> "BZIP2"
        kHdr.isEmpty() -> ""
        else -> "Raw / Custom"
    }

    private fun indexOfBytes(haystack: ByteArray, haystackLen: Int, needle: ByteArray, startIdx: Int = 0): Int {
        val nLen = needle.size
        if (nLen == 0 || startIdx < 0 || startIdx + nLen > haystackLen) return -1
        val first = needle[0]
        val maxStart = haystackLen - nLen
        var i = startIdx
        while (i <= maxStart) {
            if (haystack[i] == first) {
                var j = 1
                while (j < nLen && haystack[i + j] == needle[j]) j++
                if (j == nLen) return i
            }
            i++
        }
        return -1
    }

    private fun extractLinuxBanner(buf: ByteArray, len: Int, prefix: ByteArray): String? {
        var searchFrom = 0
        while (searchFrom < len) {
            val idx = indexOfBytes(buf, len, prefix, searchFrom)
            if (idx < 0) return null
            val after = idx + prefix.size
            if (after < len && (buf[after].toInt() and 0xFF) in '0'.code..'9'.code) {
                val maxEnd = minOf(len, idx + 180)
                var end = after
                while (end < maxEnd && (buf[end].toInt() and 0xFF) in 0x20..0x7E) end++
                if (end > after + 4) {
                    val s = String(buf, idx, end - idx, Charsets.US_ASCII).trim()
                    if (s.contains('.')) return s
                }
            }
            searchFrom = after
        }
        return null
    }
}
