package com.dev.bootkit.data.flash

import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.Collections
import java.util.concurrent.TimeUnit

object RootShell {
    @Volatile
    private var cachedMountMaster: Boolean? = null
    @Volatile
    private var lastRootOk: Boolean = false

    fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

    fun hasRoot(): Boolean {
        if (!lastRootOk) cachedMountMaster = null
        val out = runCapture("id -u", timeoutSeconds = 6L)
        return out.any { it.trim() == "0" }.also { lastRootOk = it }
    }

    fun runCapture(script: String, timeoutSeconds: Long = 20L): List<String> {
        val lines = Collections.synchronizedList(mutableListOf<String>())
        val rc = runStreaming(script, onLine = { lines += it }, timeoutSeconds = timeoutSeconds)
        return if (rc == 0) synchronized(lines) { lines.toList() } else emptyList()
    }

    fun runStreaming(
        script: String,
        onLine: (String) -> Unit,
        timeoutSeconds: Long = 180L,
    ): Int {
        val useMountMaster = cachedMountMaster ?: run {
            val probe = execRaw(listOf("su", "--mount-master", "-c", "sh"), "id -u\n", 5L) { }
            (probe == 0).also { cachedMountMaster = it }
        }
        val cmd = if (useMountMaster) {
            listOf("su", "--mount-master", "-c", "sh")
        } else {
            listOf("su", "-c", "sh")
        }
        return execRaw(cmd, "$script\nexit\n", timeoutSeconds, onLine)
    }

    private fun execRaw(
        command: List<String>,
        stdinScript: String,
        timeoutSeconds: Long,
        onLine: (String) -> Unit,
    ): Int {
        val proc = try {
            ProcessBuilder(command).redirectErrorStream(true).start()
        } catch (_: Exception) {
            return 127
        }
        val readerThread = Thread {
            runCatching {
                BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        onLine(line)
                    }
                }
            }
        }.apply {
            isDaemon = true
            start()
        }
        return try {
            runCatching {
                proc.outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
                    writer.write(stdinScript)
                    writer.flush()
                }
            }
            val finished = proc.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                proc.destroyForcibly()
                readerThread.join(1000L)
                onLine("! Command timed out after ${timeoutSeconds}s.")
                124
            } else {
                readerThread.join(1500L)
                proc.exitValue()
            }
        } catch (_: Exception) {
            proc.destroyForcibly()
            1
        }
    }
}
