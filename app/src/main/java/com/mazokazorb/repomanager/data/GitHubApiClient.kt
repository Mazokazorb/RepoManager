package com.mazokazorb.repomanager.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

class GitHubApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    private fun baseRequest(url: String, token: String): Request.Builder {
        return Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", "2022-11-28")
    }

    suspend fun getAuthenticatedUser(token: String): Result<GitHubUser> = withContext(Dispatchers.IO) {
        runCatching {
            val req = baseRequest("https://api.github.com/user", token).get().build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val obj = JSONObject(body)
                GitHubUser(
                    login = obj.getString("login"),
                    name = obj.optString("name", "").ifBlank { obj.getString("login") },
                    avatarUrl = obj.optString("avatar_url", ""),
                    publicRepos = obj.optInt("public_repos", 0),
                    privateRepos = obj.optInt("total_private_repos", 0)
                )
            }
        }
    }

    suspend fun listRepositories(token: String): Result<List<GitHubRepo>> = withContext(Dispatchers.IO) {
        runCatching {
            val all = mutableListOf<GitHubRepo>()
            var page = 1
            while (true) {
                val url = "https://api.github.com/user/repos?affiliation=owner&sort=updated&per_page=100&page=$page"
                val req = baseRequest(url, token).get().build()
                val arr = client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (!res.isSuccessful) error(parseError(res.code, body))
                    JSONArray(body)
                }
                if (arr.length() == 0) break
                for (i in 0 until arr.length()) {
                    all.add(parseRepo(arr.getJSONObject(i)))
                }
                if (arr.length() < 100) break
                page++
            }
            all
        }
    }

    suspend fun createRepository(
        token: String,
        name: String,
        description: String,
        homepage: String,
        isPrivate: Boolean,
        autoInit: Boolean
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("name", name.trim())
                put("description", description.trim())
                if (homepage.isNotBlank()) put("homepage", homepage.trim())
                put("private", isPrivate)
                put("auto_init", autoInit)
            }
            val req = baseRequest("https://api.github.com/user/repos", token)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                parseRepo(JSONObject(body))
            }
        }
    }

    suspend fun updateRepository(
        token: String,
        owner: String,
        repo: String,
        newName: String? = null,
        description: String? = null,
        homepage: String? = null,
        isPrivate: Boolean? = null
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                if (!newName.isNullOrBlank() && newName != repo) put("name", newName.trim())
                if (description != null) put("description", description.trim())
                if (homepage != null) put("homepage", homepage.trim())
                if (isPrivate != null) put("private", isPrivate)
            }
            val req = baseRequest("https://api.github.com/repos/$owner/$repo", token)
                .patch(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                parseRepo(JSONObject(body))
            }
        }
    }

    suspend fun deleteRepository(
        token: String,
        owner: String,
        repo: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val req = baseRequest("https://api.github.com/repos/$owner/$repo", token)
                .delete()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
            }
        }
    }

    // --- Contents (File Explorer) ---

    suspend fun listContents(
        token: String,
        owner: String,
        repo: String,
        path: String,
        branch: String
    ): Result<List<GitHubContentItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedPath = GitHubFormatters.encodeRepoPath(path)
            val suffix = if (encodedPath.isEmpty()) "" else "/$encodedPath"
            val url = "https://api.github.com/repos/$owner/$repo/contents$suffix?ref=$branch"
            val req = baseRequest(url, token).get().build()
            client.newCall(req).execute().use { res ->
                if (res.code == 404) return@runCatching emptyList()
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val arr = JSONArray(body)
                val items = mutableListOf<GitHubContentItem>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    items.add(
                        GitHubContentItem(
                            name = o.getString("name"),
                            path = o.getString("path"),
                            sha = o.getString("sha"),
                            size = o.optLong("size", 0L),
                            type = o.getString("type")
                        )
                    )
                }
                items.sortedWith(compareByDescending<GitHubContentItem> { it.isDir }.thenBy { it.name.lowercase() })
            }
        }
    }

    suspend fun readFileBytes(
        token: String,
        owner: String,
        repo: String,
        path: String,
        branch: String
    ): Result<Pair<String, ByteArray>> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedPath = GitHubFormatters.encodeRepoPath(path)
            val url = "https://api.github.com/repos/$owner/$repo/contents/$encodedPath?ref=$branch"
            val req = baseRequest(url, token).get().build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val obj = JSONObject(body)
                val sha = obj.getString("sha")
                val rawBase64 = obj.optString("content", "").replace("\n", "").replace("\r", "")
                val decoded = Base64.decode(rawBase64, Base64.DEFAULT)
                sha to decoded
            }
        }
    }

    suspend fun uploadOrUpdateFile(
        token: String,
        owner: String,
        repo: String,
        branch: String,
        path: String,
        bytes: ByteArray,
        commitMessage: String,
        knownSha: String? = null
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedPath = GitHubFormatters.encodeRepoPath(path)
            var lastError: Throwable? = null
            for (attempt in 0..1) {
                val sha = knownSha ?: getFileSha(token, owner, repo, branch, encodedPath)
                val encodedContent = Base64.encodeToString(bytes, Base64.NO_WRAP)
                val payload = JSONObject().apply {
                    put("message", commitMessage)
                    put("content", encodedContent)
                    put("branch", branch)
                    if (sha != null) put("sha", sha)
                }
                val url = "https://api.github.com/repos/$owner/$repo/contents/$encodedPath"
                val req = baseRequest(url, token)
                    .put(payload.toString().toRequestBody(jsonMedia))
                    .build()
                val result = client.newCall(req).execute().use { res ->
                    val body = res.body?.string().orEmpty()
                    if (res.isSuccessful) {
                        true
                    } else {
                        lastError = IllegalStateException(parseError(res.code, body))
                        false
                    }
                }
                if (result) return@runCatching
                if (attempt == 0) delay(900)
            }
            throw (lastError ?: IllegalStateException("Falha ao enviar arquivo"))
        }
    }

    suspend fun deleteFile(
        token: String,
        owner: String,
        repo: String,
        branch: String,
        path: String,
        sha: String,
        commitMessage: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedPath = GitHubFormatters.encodeRepoPath(path)
            val payload = JSONObject().apply {
                put("message", commitMessage)
                put("sha", sha)
                put("branch", branch)
            }
            val url = "https://api.github.com/repos/$owner/$repo/contents/$encodedPath"
            val req = baseRequest(url, token)
                .delete(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
            }
        }
    }

    private fun getFileSha(
        token: String,
        owner: String,
        repo: String,
        branch: String,
        encodedPath: String
    ): String? {
        val url = "https://api.github.com/repos/$owner/$repo/contents/$encodedPath?ref=$branch"
        val req = baseRequest(url, token).get().build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            return runCatching { JSONObject(body).optString("sha", "").ifBlank { null } }.getOrNull()
        }
    }

    // --- GitHub Pages ---

    suspend fun getPagesInfo(
        token: String,
        owner: String,
        repo: String
    ): Result<GitHubPagesInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val req = baseRequest("https://api.github.com/repos/$owner/$repo/pages", token)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                if (res.code == 404) return@runCatching null
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val obj = JSONObject(body)
                val source = obj.optJSONObject("source")
                GitHubPagesInfo(
                    htmlUrl = obj.optString("html_url", "https://$owner.github.io/$repo/"),
                    status = obj.optString("status", "built"),
                    branch = source?.optString("branch", "main") ?: "main",
                    path = source?.optString("path", "/") ?: "/"
                )
            }
        }
    }

    suspend fun enablePages(
        token: String,
        owner: String,
        repo: String,
        branch: String = "main",
        path: String = "/"
    ): Result<GitHubPagesInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("source", JSONObject().apply {
                    put("branch", branch)
                    put("path", path)
                })
            }
            val req = baseRequest("https://api.github.com/repos/$owner/$repo/pages", token)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful && res.code != 409) {
                    error(parseError(res.code, body))
                }
                if (res.code == 409) {
                    val putReq = baseRequest("https://api.github.com/repos/$owner/$repo/pages", token)
                        .put(payload.toString().toRequestBody(jsonMedia))
                        .build()
                    client.newCall(putReq).execute().use { putRes ->
                        val putBody = putRes.body?.string().orEmpty()
                        if (!putRes.isSuccessful) error(parseError(putRes.code, putBody))
                    }
                    return@runCatching GitHubPagesInfo(
                        htmlUrl = "https://$owner.github.io/$repo/",
                        status = "building",
                        branch = branch,
                        path = path
                    )
                }
                val obj = JSONObject(body)
                GitHubPagesInfo(
                    htmlUrl = obj.optString("html_url", "https://$owner.github.io/$repo/"),
                    status = obj.optString("status", "building"),
                    branch = branch,
                    path = path
                )
            }
        }
    }

    // --- GitHub Actions ---

    suspend fun listWorkflows(
        token: String,
        owner: String,
        repo: String
    ): Result<List<GitHubWorkflow>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = baseRequest("https://api.github.com/repos/$owner/$repo/actions/workflows", token)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val arr = JSONObject(body).optJSONArray("workflows") ?: JSONArray()
                val list = mutableListOf<GitHubWorkflow>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        GitHubWorkflow(
                            id = o.getLong("id"),
                            name = o.getString("name"),
                            path = o.optString("path", ""),
                            state = o.optString("state", "active")
                        )
                    )
                }
                list
            }
        }
    }

    suspend fun listWorkflowRuns(
        token: String,
        owner: String,
        repo: String
    ): Result<List<GitHubWorkflowRun>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = baseRequest("https://api.github.com/repos/$owner/$repo/actions/runs?per_page=15", token)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val arr = JSONObject(body).optJSONArray("workflow_runs") ?: JSONArray()
                val list = mutableListOf<GitHubWorkflowRun>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    list.add(
                        GitHubWorkflowRun(
                            id = o.getLong("id"),
                            name = o.optString("name", "Workflow"),
                            status = o.optString("status", "queued"),
                            conclusion = o.optString("conclusion", "").let { if (it == "null") "" else it },
                            headBranch = o.optString("head_branch", "main"),
                            htmlUrl = o.optString("html_url", ""),
                            createdAt = o.optString("created_at", "").take(16).replace("T", " ")
                        )
                    )
                }
                list
            }
        }
    }

    suspend fun dispatchWorkflow(
        token: String,
        owner: String,
        repo: String,
        workflowId: Long,
        ref: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply { put("ref", ref) }
            val url = "https://api.github.com/repos/$owner/$repo/actions/workflows/$workflowId/dispatches"
            val req = baseRequest(url, token)
                .post(payload.toString().toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
            }
        }
    }

    suspend fun rerunWorkflow(
        token: String,
        owner: String,
        repo: String,
        runId: Long
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://api.github.com/repos/$owner/$repo/actions/runs/$runId/rerun"
            val req = baseRequest(url, token)
                .post("".toRequestBody(jsonMedia))
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
            }
        }
    }

    // --- Releases ---

    suspend fun listReleases(
        token: String,
        owner: String,
        repo: String
    ): Result<List<GitHubRelease>> = withContext(Dispatchers.IO) {
        runCatching {
            val req = baseRequest("https://api.github.com/repos/$owner/$repo/releases?per_page=15", token)
                .get()
                .build()
            client.newCall(req).execute().use { res ->
                val body = res.body?.string().orEmpty()
                if (!res.isSuccessful) error(parseError(res.code, body))
                val arr = JSONArray(body)
                val list = mutableListOf<GitHubRelease>()
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val assetsArr = o.optJSONArray("assets") ?: JSONArray()
                    val assets = mutableListOf<GitHubReleaseAsset>()
                    for (j in 0 until assetsArr.length()) {
                        val a = assetsArr.getJSONObject(j)
                        assets.add(
                            GitHubReleaseAsset(
                                id = a.getLong("id"),
                                name = a.getString("name"),
                                size = a.optLong("size", 0L),
                                browserDownloadUrl = a.getString("browser_download_url"),
                                apiUrl = a.getString("url")
                            )
                        )
                    }
                    list.add(
                        GitHubRelease(
                            id = o.getLong("id"),
                            tagName = o.optString("tag_name", ""),
                            name = o.optString("name", "").ifBlank { o.optString("tag_name", "") },
                            publishedAt = o.optString("published_at", "").take(10),
                            htmlUrl = o.optString("html_url", ""),
                            assets = assets
                        )
                    )
                }
                list
            }
        }
    }

    suspend fun downloadReleaseAsset(
        context: Context,
        token: String,
        asset: GitHubReleaseAsset
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url(asset.apiUrl)
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/octet-stream")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .get()
                .build()

            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("Erro ao baixar asset (${res.code})")
                val input = res.body?.byteStream() ?: error("Resposta vazia")

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, asset.name)
                        put(
                            MediaStore.Downloads.MIME_TYPE,
                            if (asset.name.endsWith(".apk")) "application/vnd.android.package-archive" else "application/octet-stream"
                        )
                        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    }
                    val resolver = context.contentResolver
                    val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                        ?: error("Falha ao criar arquivo em Downloads")
                    resolver.openOutputStream(uri)?.use { out ->
                        input.copyTo(out)
                    } ?: error("Falha ao gravar arquivo")
                    "Salvo em Downloads/${asset.name}"
                } else {
                    val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
                    val outFile = File(dir, asset.name)
                    outFile.outputStream().use { out -> input.copyTo(out) }
                    "Salvo em ${outFile.absolutePath}"
                }
            }
        }
    }

    private fun parseRepo(o: JSONObject): GitHubRepo {
        val owner = o.getJSONObject("owner").getString("login")
        return GitHubRepo(
            id = o.getLong("id"),
            name = o.getString("name"),
            fullName = o.getString("full_name"),
            ownerLogin = owner,
            description = o.optString("description", "").let { if (it == "null") "" else it },
            homepage = o.optString("homepage", "").let { if (it == "null") "" else it },
            isPrivate = o.getBoolean("private"),
            defaultBranch = o.optString("default_branch", "main"),
            htmlUrl = o.getString("html_url"),
            hasPages = o.optBoolean("has_pages", false),
            stars = o.optInt("stargazers_count", 0),
            updatedAt = o.optString("updated_at", "").take(10)
        )
    }

    private fun parseError(code: Int, body: String): String {
        val msg = runCatching { JSONObject(body).optString("message", "") }.getOrNull().orEmpty()
        return when (code) {
            401 -> "Token inválido ou expirado (401)."
            403 -> "Permissão negada ou limite da API (403). Verifique os escopos 'repo', 'delete_repo' e 'workflow'."
            404 -> "Recurso não encontrado ou sem permissão (404)."
            422 -> "Dados inválidos: ${msg.ifBlank { "verifique os campos informados" }}"
            else -> "Erro HTTP $code: ${msg.ifBlank { body.take(120) }}"
        }
    }
}
