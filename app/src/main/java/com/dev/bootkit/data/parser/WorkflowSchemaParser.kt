package com.dev.bootkit.data.parser

import com.dev.bootkit.data.model.WorkflowInputSpec
import com.dev.bootkit.data.model.WorkflowInputType

data class ParsedWorkflowSchema(
    val displayName: String,
    val supportsDispatch: Boolean,
    val inputs: List<WorkflowInputSpec>,
)

object WorkflowSchemaParser {
    private val SHA_LINE_RE = Regex("""^([0-9a-fA-F]{64})\s+\*?(.+)$""")
    private val KEY_VAL_RE = Regex("""^([A-Za-z0-9_.-]+):\s*(.*)$""")

    val WORKFLOW_CATEGORIES = listOf("All", "Build", "Release & Channel", "Updates & Tools", "Diagnostics", "Automation")

    fun categorizeWorkflow(fileName: String, displayName: String = ""): String {
        val f = fileName.lowercase()
        val n = displayName.lowercase()
        return when {
            f.startsWith("build-") || f == "auto-build.yml" || f == "reproduce.yml" || n.contains("build kernel") -> "Build"
            f == "promote-release.yml" || f == "channel-manager.yml" || f == "news-feed.yml" ||
                f == "weekly-digest.yml" || f == "clean-releases.yml" || f == "cleanup.yml" -> "Release & Channel"
            f == "check-updates.yml" || f == "update-toolchain.yml" || f == "state-backup.yml" ||
                f == "deploy-bot.yml" || f == "auto-retry.yml" -> "Updates & Tools"
            f == "dry-run.yml" || f == "preflight.yml" || f == "test-susfs.yml" ||
                f == "compat-matrix.yml" || f == "validate.yml" -> "Diagnostics"
            f.startsWith("add-") -> "Automation"
            else -> "Updates & Tools"
        }
    }

    fun parseSha256Sums(text: String, targetFileName: String): String {
        val targetLow = targetFileName.trim().lowercase()
        var firstHex = ""
        for (rawLine in text.lineSequence()) {
            val m = SHA_LINE_RE.matchEntire(rawLine.trim()) ?: continue
            val hex = m.groupValues[1].lowercase()
            val fname = m.groupValues[2].trim().substringAfterLast('/').substringAfterLast('\\').lowercase()
            if (firstHex.isEmpty()) firstHex = hex
            if (targetLow.isNotEmpty() && fname == targetLow) return hex
        }
        return if (targetLow.isEmpty()) firstHex else ""
    }

    fun parseWorkflowDispatch(yamlText: String): ParsedWorkflowSchema {
        var workflowName = ""
        val lines = yamlText.lines()
        for (line in lines) {
            if (!line.startsWith(" ") && !line.startsWith("\t") && line.startsWith("name:")) {
                workflowName = unquoteYaml(line.removePrefix("name:"))
                break
            }
        }

        var inOnBlock = false
        var onChildIndent = -1
        var wdIndent = -1
        var inputsIndent = -1
        var inputKeyIndent = -1

        var currentKey: String? = null
        var curDesc = ""
        var curType = WorkflowInputType.STRING
        var curRequired = false
        var curDefault = ""
        val curOptions = mutableListOf<String>()
        var inOptionsList = false
        var optionsParentIndent = -1
        val result = mutableListOf<WorkflowInputSpec>()

        fun flushCurrent() {
            val key = currentKey ?: return
            val finalDefault = when {
                curDefault.isNotEmpty() -> curDefault
                curType == WorkflowInputType.BOOLEAN -> "false"
                curType == WorkflowInputType.CHOICE && curOptions.isNotEmpty() -> curOptions.first()
                else -> ""
            }
            result.add(
                WorkflowInputSpec(
                    key = key,
                    description = curDesc.ifBlank { key },
                    type = curType,
                    required = curRequired,
                    defaultValue = finalDefault,
                    options = curOptions.toList(),
                ),
            )
            currentKey = null
            curDesc = ""
            curType = WorkflowInputType.STRING
            curRequired = false
            curDefault = ""
            curOptions.clear()
            inOptionsList = false
            optionsParentIndent = -1
        }

        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val indent = raw.indexOfFirst { it != ' ' }.let { if (it < 0) 0 else it }

            if (wdIndent < 0) {
                if (indent == 0) {
                    if (inOnBlock && (trimmed.startsWith("- ") || trimmed.startsWith("-\t"))) {
                        if (onChildIndent < 0) onChildIndent = 0
                        if (onChildIndent == 0 && unquoteYaml(trimmed.substring(1)) == "workflow_dispatch") {
                            return ParsedWorkflowSchema(workflowName, true, emptyList())
                        }
                        continue
                    }
                    val isOnHeader = trimmed.startsWith("on:") || trimmed.startsWith("\"on\":") || trimmed.startsWith("'on':")
                    if (isOnHeader) {
                        val onVal = stripYamlTrailingComment(trimmed.substringAfter(':')).trim()
                        when {
                            onVal.startsWith("[") && onVal.endsWith("]") -> {
                                val inlineEvents = onVal.substring(1, onVal.length - 1).split(',').map { unquoteYaml(it) }
                                if (inlineEvents.any { it == "workflow_dispatch" }) {
                                    return ParsedWorkflowSchema(workflowName, true, emptyList())
                                }
                                inOnBlock = false
                                onChildIndent = -1
                            }
                            onVal.isNotEmpty() -> {
                                if (unquoteYaml(onVal) == "workflow_dispatch") {
                                    return ParsedWorkflowSchema(workflowName, true, emptyList())
                                }
                                inOnBlock = false
                                onChildIndent = -1
                            }
                            else -> {
                                inOnBlock = true
                                onChildIndent = -1
                            }
                        }
                    } else {
                        inOnBlock = false
                        onChildIndent = -1
                    }
                    continue
                }

                if (!inOnBlock) continue
                if (onChildIndent < 0) onChildIndent = indent
                if (indent == onChildIndent) {
                    if (trimmed.startsWith("- ") || trimmed.startsWith("-\t")) {
                        if (unquoteYaml(trimmed.substring(1)) == "workflow_dispatch") {
                            return ParsedWorkflowSchema(workflowName, true, emptyList())
                        }
                    } else if (trimmed == "workflow_dispatch:" || trimmed.startsWith("workflow_dispatch:")) {
                        wdIndent = indent
                    }
                }
                continue
            }

            if (indent <= wdIndent) {
                flushCurrent()
                break
            }
            if (inputsIndent < 0) {
                if (trimmed == "inputs:" || trimmed.startsWith("inputs:")) inputsIndent = indent
                continue
            }
            if (indent <= inputsIndent) {
                flushCurrent()
                break
            }
            if (inputKeyIndent < 0) inputKeyIndent = indent
            if (indent == inputKeyIndent) {
                flushCurrent()
                KEY_VAL_RE.matchEntire(trimmed)?.let { currentKey = it.groupValues[1] }
                continue
            }
            if (currentKey == null) continue

            val isListEntry = trimmed.startsWith("- ") || trimmed.startsWith("-\t")
            if (inOptionsList && indent >= optionsParentIndent && isListEntry) {
                val item = unquoteYaml(trimmed.substring(1))
                if (item.isNotEmpty()) curOptions.add(item)
                continue
            } else if (inOptionsList && (indent < optionsParentIndent || !isListEntry)) {
                inOptionsList = false
            }

            val propMatch = KEY_VAL_RE.matchEntire(trimmed) ?: continue
            val propName = propMatch.groupValues[1]
            val propVal = propMatch.groupValues[2].trim()
            when (propName) {
                "description" -> curDesc = unquoteYaml(propVal)
                "required" -> curRequired = unquoteYaml(propVal).equals("true", ignoreCase = true)
                "default" -> curDefault = unquoteYaml(propVal)
                "type" -> curType = when (unquoteYaml(propVal).lowercase()) {
                    "boolean" -> WorkflowInputType.BOOLEAN
                    "choice" -> WorkflowInputType.CHOICE
                    else -> WorkflowInputType.STRING
                }
                "options" -> {
                    val cleanOptions = stripYamlTrailingComment(propVal)
                    if (cleanOptions.startsWith("[") && cleanOptions.endsWith("]")) {
                        cleanOptions.substring(1, cleanOptions.length - 1)
                            .split(',')
                            .map { unquoteYaml(it) }
                            .filter { it.isNotEmpty() }
                            .forEach { curOptions.add(it) }
                    } else {
                        inOptionsList = true
                        optionsParentIndent = indent
                    }
                }
            }
        }
        flushCurrent()

        return ParsedWorkflowSchema(workflowName, wdIndent >= 0, result)
    }

    private fun stripYamlTrailingComment(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || s.startsWith("#")) return ""
        var inSingle = false
        var inDouble = false
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            when {
                inDouble -> {
                    if (ch == '\\' && i + 1 < s.length) {
                        i += 2
                        continue
                    } else if (ch == '"') inDouble = false
                }
                inSingle -> {
                    if (ch == '\'' && i + 1 < s.length && s[i + 1] == '\'') {
                        i += 2
                        continue
                    } else if (ch == '\'') inSingle = false
                }
                else -> {
                    if (ch == '"') inDouble = true
                    else if (ch == '\'') inSingle = true
                    else if (ch == '#' && (i == 0 || s[i - 1].isWhitespace())) {
                        return s.substring(0, i).trim()
                    }
                }
            }
            i++
        }
        return s
    }

    private fun unquoteYaml(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return ""
        if (s.startsWith("\"")) {
            val sb = StringBuilder()
            var i = 1
            while (i < s.length) {
                val ch = s[i]
                if (ch == '\\' && i + 1 < s.length) {
                    val next = s[i + 1]
                    when (next) {
                        '"', '\\', '/' -> sb.append(next)
                        'n' -> sb.append('\n')
                        't' -> sb.append('\t')
                        else -> {
                            sb.append(ch)
                            sb.append(next)
                        }
                    }
                    i += 2
                    continue
                }
                if (ch == '"') return sb.toString()
                sb.append(ch)
                i++
            }
            return stripYamlTrailingComment(s.substring(1))
        }
        if (s.startsWith("'")) {
            val sb = StringBuilder()
            var i = 1
            while (i < s.length) {
                val ch = s[i]
                if (ch == '\'') {
                    if (i + 1 < s.length && s[i + 1] == '\'') {
                        sb.append('\'')
                        i += 2
                        continue
                    }
                    return sb.toString()
                }
                sb.append(ch)
                i++
            }
            return stripYamlTrailingComment(s.substring(1))
        }
        return stripYamlTrailingComment(s)
    }
}
