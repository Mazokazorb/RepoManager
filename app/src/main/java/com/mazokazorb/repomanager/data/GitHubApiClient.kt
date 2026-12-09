package com.mazokazorb.repomanager.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GitHubApiClient {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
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
                    val o = arr.getJSONObject(i)
                    all.add(parseRepo(o))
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
        isPrivate: Boolean,
        autoInit: Boolean
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("name", name.trim())
                put("description", description.trim())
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

    suspend fun updateRepositoryVisibility(
        token: String,
        owner: String,
        repo: String,
        isPrivate: Boolean,
        description: String? = null
    ): Result<GitHubRepo> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = JSONObject().apply {
                put("private", isPrivate)
                if (description != null) put("description", description)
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

    suspend fun uploadOrUpdateFile(
        token: String,
        owner: String,
        repo: String,
        branch: String,
        path: String,
        bytes: ByteArray,
        commitMessage: String
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanPath = path.trimStart('/')
            val existingSha = getFileSha(token, owner, repo, branch, cleanPath)
            val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val payload = JSONObject().apply {
                put("message", commitMessage)
                put("content", encoded)
                put("branch", branch)
                if (existingSha != null) {
                    put("sha", existingSha)
                }
            }
            val url = "https://api.github.com/repos/$owner/$repo/contents/$cleanPath"
            val req = baseRequest(url, token)
                .put(payload.toString().toRequestBody(jsonMedia))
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
        path: String
    ): String? {
        val url = "https://api.github.com/repos/$owner/$repo/contents/$path?ref=$branch"
        val req = baseRequest(url, token).get().build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) return null
            val body = res.body?.string().orEmpty()
            return runCatching { JSONObject(body).optString("sha", "").ifBlank { null } }.getOrNull()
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
            403 -> "Permissão negada ou limite da API atingido (403). Verifique os escopos 'repo' e 'delete_repo'."
            404 -> "Recurso não encontrado ou sem permissão (404)."
            422 -> "Dados inválidos: ${msg.ifBlank { "verifique o nome do repositório" }}"
            else -> "Erro HTTP $code: ${msg.ifBlank { body.take(120) }}"
        }
    }
}
