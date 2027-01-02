package com.dev.bootkit.data.network

import com.dev.bootkit.BuildConfig
import com.dev.bootkit.data.model.AppChangelogEntry
import com.dev.bootkit.data.model.AppUpdateInfo
import com.dev.bootkit.data.model.GitHubRelease
import com.dev.bootkit.data.model.GitHubWorkflowsResponse
import com.dev.bootkit.data.model.ReleaseViewItem
import com.dev.bootkit.data.model.UpdateChannel
import com.dev.bootkit.data.model.WorkflowDefinition
import com.dev.bootkit.data.model.WorkflowJobSummary
import com.dev.bootkit.data.model.WorkflowJobsResponse
import com.dev.bootkit.data.model.WorkflowRunSummary
import com.dev.bootkit.data.model.WorkflowRunsResponse
import com.dev.bootkit.data.parser.ParsedWorkflowSchema
import com.dev.bootkit.data.parser.ReleaseParser
import com.dev.bootkit.data.parser.WorkflowSchemaParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.io.IOException
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

class GitHubClient {
    private val json = ReleaseParser.json

    private fun buildHeaders(
        token: String = "",
        noCache: Boolean = false,
        accept: String = "application/vnd.github+json",
    ): Map<String, String> = buildMap {
        put("Accept", accept)
        put("User-Agent", "Bootkit-Android/${BuildConfig.VERSION_NAME}")
        if (noCache) put("Cache-Control", "no-cache")
        val clean = sanitizePat(token)
        if (clean.isNotBlank()) put("Authorization", "Bearer $clean")
    }

    suspend fun fetchReleases(repo: String, token: String = ""): List<ReleaseViewItem> =
        withContext(Dispatchers.IO) {
            val url = buildRepoApiUrl(repo, listOf("releases"), mapOf("per_page" to "40"))
            val body = executeGetWithPublicFallback(url, token, repo, "Contents: Read")
            json.decodeFromString(ListSerializer(GitHubRelease.serializer()), body)
                .filter { it.tagName.lowercase(Locale.US) !in ReleaseParser.IGNORED_TAGS }
                .map { ReleaseParser.toViewItem(it) }
        }

    suspend fun verifyToken(repo: String, token: String): String = withContext(Dispatchers.IO) {
        val clean = sanitizePat(token)
        if (clean.isBlank()) throw IOException("Enter a GitHub PAT first.")
        val url = buildRepoApiUrl(repo, emptyList())
        val body = executeGet(url, clean, noCache = true, repo = repo, requiredPermissions = "Metadata: Read")
        val obj = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
        val fullName = obj?.get("full_name")?.jsonPrimitive?.contentOrNull ?: repo
        "Token accepted for $fullName"
    }

    suspend fun downloadFile(
        url: String,
        destFile: File,
        token: String = "",
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): File = withContext(Dispatchers.IO) {
        val parsedUrl = BootkitHttp.parseHttpsUri(url)
        destFile.parentFile?.mkdirs()
        val tmpFile = File(destFile.parentFile, "${destFile.name}.part")
        val isApiUrl = BootkitHttp.isAllowedHttpsUri(parsedUrl, setOf("api.github.com"))
        val headers = buildHeaders(
            token = if (isApiUrl) token else "",
            accept = if (isApiUrl && RELEASE_ASSET_API_PATH_RE.matches(parsedUrl.rawPath.orEmpty())) {
                "application/octet-stream"
            } else {
                "application/vnd.github+json"
            },
        ) + ("Accept-Encoding" to "identity")
        val ctx = currentCoroutineContext()
        try {
            var total = -1L
            var copied = 0L
            BootkitHttp.execute(
                url = parsedUrl.toString(),
                headers = headers,
                connectTimeoutMs = 20_000,
                readTimeoutMs = 60_000,
                followRedirects = true,
            ).use { resp ->
                if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code}).")
                val input = resp.inputStream() ?: throw IOException("Empty download response.")
                total = resp.contentLength
                if (total > MAX_DOWNLOAD_FILE_BYTES) {
                    throw IOException("Download exceeds maximum allowed size ($MAX_DOWNLOAD_FILE_BYTES bytes).")
                }
                input.use { stream ->
                    tmpFile.outputStream().use { output ->
                        copied = BootkitHttp.copyStreamWithLimit(
                            input = stream,
                            output = output,
                            maxBytes = MAX_DOWNLOAD_FILE_BYTES,
                            label = "Download",
                            bufSize = 65536,
                            onBeforeRead = { ctx.ensureActive() },
                            onChunk = { bytes -> onProgress(bytes, total) },
                        )
                        output.flush()
                    }
                }
            }
            if (copied <= 0L || (total > 0L && copied != total)) {
                throw IOException("Incomplete download ($copied of ${if (total > 0L) total else "?"} bytes).")
            }
            replaceAtomically(tmpFile, destFile)
            destFile
        } catch (t: Throwable) {
            runCatching { tmpFile.delete() }
            throw t
        }
    }

    suspend fun fetchRepositoryWorkflows(repo: String, token: String): List<WorkflowDefinition> =
        withContext(Dispatchers.IO) {
            val url = buildRepoApiUrl(repo, listOf("actions", "workflows"), mapOf("per_page" to "60"))
            val body = executeGetWithPublicFallback(url, token, repo, "Actions: Read")
            val parsed = json.decodeFromString(GitHubWorkflowsResponse.serializer(), body)
            parsed.workflows
                .filter {
                    it.state == "active" &&
                        it.path.startsWith(".github/workflows/") &&
                        (it.path.endsWith(".yml") || it.path.endsWith(".yaml"))
                }
                .map { wf ->
                    val fileName = wf.path.substringAfterLast('/')
                    WorkflowDefinition(
                        fileName = fileName,
                        displayName = wf.name.ifBlank { fileName },
                        category = WorkflowSchemaParser.categorizeWorkflow(fileName, wf.name),
                        htmlUrl = wf.htmlUrl,
                    )
                }
                .sortedWith(
                    compareBy(
                        { WorkflowSchemaParser.WORKFLOW_CATEGORIES.indexOf(it.category).let { i -> if (i < 0) 99 else i } },
                        { it.displayName.lowercase(Locale.US) },
                    ),
                )
        }

    suspend fun fetchWorkflowSchema(
        repo: String,
        fileName: String,
        ref: String = "HEAD",
        token: String = "",
    ): ParsedWorkflowSchema = withContext(Dispatchers.IO) {
        if (!isValidWorkflowFile(fileName)) throw IOException("Invalid workflow filename.")
        val cleanToken = sanitizePat(token)
        val rawUrl = buildRawWorkflowUrl(repo, fileName, ref)
        val yaml = if (cleanToken.isNotBlank()) {
            val apiUrl = buildRepoApiUrl(
                repo,
                listOf("contents", ".github", "workflows", fileName),
                mapOf("ref" to ref),
            )
            try {
                executeGet(apiUrl, cleanToken, noCache = true, repo = repo, requiredPermissions = "Contents: Read", accept = "application/vnd.github.raw+json")
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: IOException) {
                executeGet(rawUrl, "", noCache = true, repo = repo, requiredPermissions = "Contents: Read")
            }
        } else {
            executeGet(rawUrl, "", noCache = true, repo = repo, requiredPermissions = "Contents: Read")
        }
        WorkflowSchemaParser.parseWorkflowDispatch(yaml)
    }

    suspend fun fetchRecentWorkflowRuns(repo: String, token: String): List<WorkflowRunSummary> =
        withContext(Dispatchers.IO) {
            val url = buildRepoApiUrl(repo, listOf("actions", "runs"), mapOf("per_page" to "30"))
            val body = executeGetWithPublicFallback(url, token, repo, "Actions: Read")
            json.decodeFromString(WorkflowRunsResponse.serializer(), body).workflowRuns
        }

    suspend fun fetchWorkflowRunJobs(repo: String, token: String, runId: Long): List<WorkflowJobSummary> =
        withContext(Dispatchers.IO) {
            val url = buildRepoApiUrl(repo, listOf("actions", "runs", runId.toString(), "jobs"), mapOf("per_page" to "20"))
            val body = executeGetWithPublicFallback(url, token, repo, "Actions: Read")
            json.decodeFromString(WorkflowJobsResponse.serializer(), body).jobs
        }

    suspend fun dispatchWorkflow(
        repo: String,
        token: String,
        workflowFile: String,
        inputs: Map<String, String>,
        ref: String = "main",
    ): Unit = withContext(Dispatchers.IO) {
        val clean = sanitizePat(token)
        if (clean.isBlank()) throw IOException("Add a GitHub PAT in Settings to trigger workflows.")
        if (!isValidWorkflowFile(workflowFile)) throw IOException("Invalid workflow filename.")
        val payload = buildJsonObject {
            put("ref", ref)
            putJsonObject("inputs") {
                inputs.forEach { (k, v) -> put(k, v) }
            }
        }.toString()
        postAction(
            url = buildRepoApiUrl(repo, listOf("actions", "workflows", workflowFile, "dispatches")),
            token = clean,
            payload = payload,
            repo = repo,
        )
    }

    suspend fun cancelWorkflowRun(repo: String, token: String, runId: Long): Unit =
        withContext(Dispatchers.IO) {
            val clean = sanitizePat(token)
            if (clean.isBlank()) throw IOException("Add a GitHub PAT in Settings to cancel runs.")
            postAction(buildRepoApiUrl(repo, listOf("actions", "runs", runId.toString(), "cancel")), clean, "{}", repo)
        }

    suspend fun rerunWorkflowRun(repo: String, token: String, runId: Long, failedOnly: Boolean): Unit =
        withContext(Dispatchers.IO) {
            val clean = sanitizePat(token)
            if (clean.isBlank()) throw IOException("Add a GitHub PAT in Settings to rerun workflows.")
            val suffix = if (failedOnly) "rerun-failed-jobs" else "rerun"
            postAction(buildRepoApiUrl(repo, listOf("actions", "runs", runId.toString(), suffix)), clean, "{}", repo)
        }

    suspend fun updateRelease(
        repo: String,
        token: String,
        releaseId: Long,
        tagName: String,
        name: String? = null,
        body: String? = null,
        draft: Boolean? = null,
        prerelease: Boolean? = null,
    ): GitHubRelease = withContext(Dispatchers.IO) {
        val clean = sanitizePat(token)
        if (clean.isBlank()) throw IOException("Add a GitHub PAT in Settings (Contents: Read & write) to edit releases.")
        if (tagName.trim().lowercase(Locale.US) in ReleaseParser.IGNORED_TAGS) {
            throw IOException("Refused to modify protected internal release '$tagName'.")
        }
        require(releaseId > 0L) { "Invalid release ID." }
        val payload = buildJsonObject {
            if (name != null) put("name", name)
            if (body != null) put("body", body)
            if (draft != null) put("draft", draft)
            if (prerelease != null) put("prerelease", prerelease)
        }.toString()
        BootkitHttp.execute(
            url = buildRepoApiUrl(repo, listOf("releases", releaseId.toString())),
            method = "PATCH",
            headers = buildHeaders(clean),
            jsonBody = payload,
            connectTimeoutMs = 20_000,
            readTimeoutMs = 60_000,
        ).use { resp ->
            val text = BootkitHttp.readBoundedString(
                resp,
                if (resp.isSuccessful) MAX_TEXT_BODY_BYTES else MAX_ERROR_BODY_BYTES,
                if (resp.isSuccessful) "GitHub response" else "GitHub error",
            )
            if (!resp.isSuccessful) {
                throw IOException(formatError(resp.code, text, repo, true, "Contents: Read & write"))
            }
            json.decodeFromString(GitHubRelease.serializer(), text)
        }
    }

    suspend fun deleteReleaseAsset(repo: String, token: String, assetId: Long): Unit =
        withContext(Dispatchers.IO) {
            val clean = sanitizePat(token)
            if (clean.isBlank()) throw IOException("Add a GitHub PAT in Settings (Contents: Read & write) to delete assets.")
            require(assetId > 0L) { "Invalid release asset ID." }
            deleteAction(
                url = buildRepoApiUrl(repo, listOf("releases", "assets", assetId.toString())),
                token = clean,
                repo = repo,
                requiredPermissions = "Contents: Read & write",
            )
        }

    suspend fun deleteRelease(
        repo: String,
        token: String,
        releaseId: Long,
        tagName: String,
        deleteTag: Boolean,
    ): Unit = withContext(Dispatchers.IO) {
        val clean = sanitizePat(token)
        if (clean.isBlank()) throw IOException("Add a GitHub PAT in Settings (Contents: Read & write) to delete releases.")
        if (tagName.trim().lowercase(Locale.US) in ReleaseParser.IGNORED_TAGS) {
            throw IOException("Refused to delete protected internal release '$tagName'.")
        }
        require(releaseId > 0L) { "Invalid release ID." }
        deleteAction(
            url = buildRepoApiUrl(repo, listOf("releases", releaseId.toString())),
            token = clean,
            repo = repo,
            requiredPermissions = "Contents: Read & write",
        )
        if (deleteTag && tagName.isNotBlank()) {
            val tagSegments = tagName.trim().split('/').filter { it.isNotEmpty() }
            if (tagSegments.isNotEmpty()) {
                deleteAction(
                    url = buildRepoApiUrl(repo, listOf("git", "refs", "tags") + tagSegments),
                    token = clean,
                    repo = repo,
                    requiredPermissions = "Contents: Read & write",
                    ignoreNotFound = true,
                )
            }
        }
    }

    suspend fun checkAppUpdate(
        currentVersion: String,
        currentVersionCode: Int,
        appRepo: String,
        channel: UpdateChannel = UpdateChannel.STABLE,
        token: String = "",
    ): AppUpdateInfo = withContext(Dispatchers.IO) {
        val releases = if (channel == UpdateChannel.STABLE) {
            val url = buildRepoApiUrl(appRepo, listOf("releases", "latest"))
            val body = executeGetWithPublicFallback(url, token, appRepo, "Contents: Read")
            listOf(json.decodeFromString(GitHubRelease.serializer(), body))
        } else {
            val url = buildRepoApiUrl(appRepo, listOf("releases"), mapOf("per_page" to "20"))
            val body = executeGetWithPublicFallback(url, token, appRepo, "Contents: Read")
            json.decodeFromString(ListSerializer(GitHubRelease.serializer()), body)
        }
        val selected = selectAppUpdateCandidate(releases, currentVersion, currentVersionCode, appRepo, channel)
            ?: return@withContext AppUpdateInfo(
                currentVersion = currentVersion,
                latestVersion = currentVersion,
                isUpdateAvailable = false,
                releaseTitle = "",
                releaseUrl = "https://github.com/$appRepo/releases",
                apkName = "",
                apkDownloadUrl = "",
                apkSizeBytes = 0L,
                expectedSha256 = "",
                releaseNotes = "",
                publishedDate = "",
            )
        val (rel, baseInfo) = selected
        val shaAsset = rel.assets.firstOrNull {
            it.name.equals("SHA256SUMS.txt", ignoreCase = true) ||
                it.name.equals("${baseInfo.apkName}.sha256", ignoreCase = true)
        }
        val expectedSha = if (baseInfo.apkName.isNotBlank() && shaAsset != null && isAllowedReleaseDownloadUrl(shaAsset.downloadUrl, appRepo)) {
            runCatching {
                val shaText = executeGet(shaAsset.downloadUrl, "", noCache = true, maxBytes = 64L * 1024L)
                WorkflowSchemaParser.parseSha256Sums(shaText, baseInfo.apkName)
            }.getOrDefault("")
        } else {
            ""
        }
        baseInfo.copy(expectedSha256 = expectedSha)
    }

    suspend fun fetchAppChangelog(
        appRepo: String,
        token: String = "",
        limit: Int = 15,
    ): List<AppChangelogEntry> = withContext(Dispatchers.IO) {
        val url = buildRepoApiUrl(appRepo, listOf("releases"), mapOf("per_page" to limit.coerceIn(1, 30).toString()))
        val body = executeGetWithPublicFallback(url, token, appRepo, "Contents: Read")
        val releases = json.decodeFromString(ListSerializer(GitHubRelease.serializer()), body)
        toAppChangelogEntries(releases, appRepo)
    }

    private fun postAction(url: String, token: String, payload: String, repo: String) {
        BootkitHttp.execute(
            url = url,
            method = "POST",
            headers = buildHeaders(token),
            jsonBody = payload,
            connectTimeoutMs = 20_000,
            readTimeoutMs = 60_000,
        ).use { resp ->
            if (!resp.isSuccessful) {
                val errBody = BootkitHttp.readBoundedString(resp, MAX_ERROR_BODY_BYTES, "GitHub error")
                throw IOException(formatError(resp.code, errBody, repo, true, "Actions: Read & write"))
            }
        }
    }

    private fun deleteAction(
        url: String,
        token: String,
        repo: String,
        requiredPermissions: String,
        ignoreNotFound: Boolean = false,
    ) {
        BootkitHttp.execute(
            url = url,
            method = "DELETE",
            headers = buildHeaders(token),
            connectTimeoutMs = 20_000,
            readTimeoutMs = 60_000,
        ).use { resp ->
            if (!resp.isSuccessful) {
                val errBody = BootkitHttp.readBoundedString(resp, MAX_ERROR_BODY_BYTES, "GitHub error")
                if (ignoreNotFound && isMissingRefError(resp.code, errBody)) return
                throw IOException(formatError(resp.code, errBody, repo, true, requiredPermissions))
            }
        }
    }

    private fun executeGetWithPublicFallback(
        url: String,
        token: String,
        repo: String,
        requiredPermissions: String,
    ): String {
        val clean = sanitizePat(token)
        return try {
            executeGet(url, clean, noCache = true, repo = repo, requiredPermissions = requiredPermissions)
        } catch (exc: IOException) {
            val shouldRetry = clean.isNotBlank() && (
                exc.message.orEmpty().contains("HTTP 401") ||
                    exc.message.orEmpty().contains("HTTP 403") ||
                    exc.message.orEmpty().contains("HTTP 404")
                )
            if (shouldRetry) {
                try {
                    executeGet(url, "", noCache = true, repo = repo, requiredPermissions = requiredPermissions)
                } catch (_: IOException) {
                    throw exc
                }
            } else {
                throw exc
            }
        }
    }

    private fun executeGet(
        url: String,
        token: String,
        noCache: Boolean = false,
        repo: String = "",
        requiredPermissions: String = "Contents: Read",
        accept: String = "application/vnd.github+json",
        maxBytes: Long = MAX_TEXT_BODY_BYTES,
    ): String {
        BootkitHttp.execute(
            url = url,
            headers = buildHeaders(token, noCache = noCache, accept = accept),
            connectTimeoutMs = 20_000,
            readTimeoutMs = 60_000,
        ).use { resp ->
            val text = BootkitHttp.readBoundedString(
                resp,
                if (resp.isSuccessful) maxBytes else MAX_ERROR_BODY_BYTES,
                if (resp.isSuccessful) "GitHub response" else "GitHub error",
            )
            if (!resp.isSuccessful) {
                throw IOException(formatError(resp.code, text, repo, token.isNotBlank(), requiredPermissions))
            }
            return text
        }
    }

    private fun formatError(
        code: Int,
        rawBody: String,
        repo: String,
        hasToken: Boolean,
        requiredPermissions: String,
    ): String {
        val apiMsg = runCatching {
            (json.parseToJsonElement(rawBody) as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
        }.getOrNull().orEmpty().trim()
        val detail = apiMsg.ifBlank { "Request failed" }
        return when (code) {
            401 -> "HTTP 401: $detail. Check your GitHub PAT in Settings."
            403 -> if (apiMsg.contains("rate limit", ignoreCase = true)) {
                "HTTP 403: GitHub API rate limit reached. Add a PAT in Settings or try later."
            } else {
                "HTTP 403: $detail. Ensure PAT grants $requiredPermissions on $repo."
            }
            404 -> if (hasToken) {
                "HTTP 404: $detail. Verify $repo and PAT access ($requiredPermissions)."
            } else {
                "HTTP 404: $repo not found or has no release yet."
            }
            else -> "HTTP $code: $detail"
        }
    }

    companion object {
        private val REPO_SLUG_RE = Regex("""^[A-Za-z0-9._-]+/[A-Za-z0-9._-]+$""")
        private val WORKFLOW_FILE_RE = Regex("""^[A-Za-z0-9._-]+\.(?:yml|yaml)$""")
        private val RELEASE_ASSET_API_PATH_RE = Regex("""^/repos/[^/]+/[^/]+/releases/assets/\d+/?$""")
        private val VERSION_CODE_MARKER_RE = Regex("""<!--\s*version-code\s*:\s*(\d+)\s*-->""", RegexOption.IGNORE_CASE)
        private val PAT_PREFIX_RE = Regex("""^(?:bearer|token)\s+""", RegexOption.IGNORE_CASE)
        private const val MAX_TEXT_BODY_BYTES = 8L * 1024L * 1024L
        private const val MAX_ERROR_BODY_BYTES = 256L * 1024L
        private const val MAX_DOWNLOAD_FILE_BYTES = 512L * 1024L * 1024L

        internal fun isMissingRefError(code: Int, rawBody: String): Boolean =
            code == 404 || (code == 422 && rawBody.contains("Reference does not exist", ignoreCase = true))

        fun sanitizePat(raw: String): String {
            var s = raw.trim().replace(Regex("[\\r\\n\\t]"), "")
            s = s.replaceFirst(PAT_PREFIX_RE, "").trim()
            return s
        }

        fun isValidRepoSlug(repo: String): Boolean {
            val clean = repo.trim()
            if (!REPO_SLUG_RE.matches(clean)) return false
            val parts = clean.split('/')
            return parts.none { it == "." || it == ".." }
        }

        fun isValidWorkflowFile(fileName: String): Boolean =
            WORKFLOW_FILE_RE.matches(fileName.trim()) && !fileName.contains("..")

        fun isAllowedReleaseDownloadUrl(url: String, appRepo: String): Boolean {
            if (!url.startsWith("https://github.com/$appRepo/releases/download/")) return false
            val uri = runCatching { BootkitHttp.parseHttpsUri(url) }.getOrNull() ?: return false
            if (!BootkitHttp.isAllowedHttpsUri(uri, setOf("github.com"))) return false
            val rawPath = uri.rawPath.orEmpty()
            val lower = rawPath.lowercase(Locale.ROOT)
            if ("%2e" in lower || "%2f" in lower || "%5c" in lower || '\\' in rawPath) return false
            return rawPath.split('/').none { it == ".." }
        }

        fun selectAppUpdateCandidate(
            releases: List<GitHubRelease>,
            currentVersion: String,
            currentVersionCode: Int,
            appRepo: String,
            channel: UpdateChannel,
        ): Pair<GitHubRelease, AppUpdateInfo>? {
            val eligible = releases.filter { rel ->
                if (rel.draft) return@filter false
                val isPre = rel.prerelease || ReleaseParser.isPrereleaseVersion(rel.tagName)
                channel == UpdateChannel.CI || !isPre
            }
            if (eligible.isEmpty()) return null
            // Order deterministically by semver so mixed marker/non-marker lists stay transitive.
            val best = eligible.maxWithOrNull { a, b ->
                ReleaseParser.compareSemver(a.tagName, b.tagName)
            } ?: return null
            val relBody = best.body.orEmpty()
            val latestVer = best.tagName.trim().trimStart('v', 'V')
            val releaseVersionCode = VERSION_CODE_MARKER_RE.find(relBody)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val apkAsset = best.assets.firstOrNull {
                it.name.endsWith(".apk", ignoreCase = true) && isAllowedReleaseDownloadUrl(it.downloadUrl, appRepo)
            }
            val isNewer = if (releaseVersionCode != null && releaseVersionCode > 0) {
                releaseVersionCode > currentVersionCode ||
                    (releaseVersionCode == currentVersionCode && ReleaseParser.compareSemver(currentVersion, latestVer) < 0)
            } else {
                ReleaseParser.compareSemver(currentVersion, latestVer) < 0
            }
            val isPre = best.prerelease || ReleaseParser.isPrereleaseVersion(best.tagName)
            return best to AppUpdateInfo(
                currentVersion = currentVersion,
                latestVersion = latestVer,
                isUpdateAvailable = isNewer && apkAsset != null,
                releaseTitle = best.name?.ifBlank { best.tagName } ?: best.tagName,
                releaseUrl = best.htmlUrl.ifBlank { "https://github.com/$appRepo/releases/tag/${best.tagName}" },
                apkName = apkAsset?.name.orEmpty(),
                apkDownloadUrl = apkAsset?.downloadUrl.orEmpty(),
                apkSizeBytes = apkAsset?.size ?: 0L,
                expectedSha256 = "",
                releaseNotes = ReleaseParser.stripMarkers(relBody),
                publishedDate = (best.publishedAt ?: best.createdAt).orEmpty().take(10),
                isNewerTagWithoutApk = isNewer && apkAsset == null,
                tagName = best.tagName,
                isPrerelease = isPre,
            )
        }

        fun toAppChangelogEntries(
            releases: List<GitHubRelease>,
            appRepo: String,
        ): List<AppChangelogEntry> = releases
            .filter { !it.draft && it.tagName.isNotBlank() }
            .map { rel ->
                val tag = rel.tagName.trim()
                val version = tag.trimStart('v', 'V')
                AppChangelogEntry(
                    tagName = tag,
                    version = version,
                    title = rel.name?.trim()?.ifBlank { tag } ?: tag,
                    publishedDate = (rel.publishedAt ?: rel.createdAt).orEmpty().take(10),
                    isPrerelease = rel.prerelease || ReleaseParser.isPrereleaseVersion(tag),
                    notes = ReleaseParser.stripMarkers(rel.body),
                    releaseUrl = rel.htmlUrl.ifBlank { "https://github.com/$appRepo/releases/tag/$tag" },
                )
            }

        fun buildRepoApiUrl(
            repo: String,
            pathSegments: List<String>,
            queryParams: Map<String, String> = emptyMap(),
        ): String {
            require(isValidRepoSlug(repo)) { "Invalid GitHub repo slug: $repo" }
            val (owner, name) = repo.trim().split('/')
            val base = buildString {
                append("https://api.github.com/repos/")
                append(BootkitHttp.encodePathSegment(owner))
                append('/')
                append(BootkitHttp.encodePathSegment(name))
                for (seg in pathSegments) {
                    append('/')
                    append(BootkitHttp.encodePathSegment(seg))
                }
            }
            if (queryParams.isEmpty()) return base
            val query = queryParams.entries.joinToString("&") { (k, v) ->
                "${BootkitHttp.encodeQueryComponent(k)}=${BootkitHttp.encodeQueryComponent(v)}"
            }
            return "$base?$query"
        }

        fun buildRawWorkflowUrl(repo: String, fileName: String, ref: String): String {
            require(isValidRepoSlug(repo)) { "Invalid GitHub repo slug: $repo" }
            require(isValidWorkflowFile(fileName)) { "Invalid workflow filename: $fileName" }
            val (owner, name) = repo.trim().split('/')
            return "https://raw.githubusercontent.com/${BootkitHttp.encodePathSegment(owner)}/${BootkitHttp.encodePathSegment(name)}/${BootkitHttp.encodePathSegment(ref)}/.github/workflows/${BootkitHttp.encodePathSegment(fileName)}"
        }

        private fun replaceAtomically(src: File, dst: File) {
            try {
                Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        }
    }
}
