package com.mazokazorb.repomanager.data

import java.net.URLEncoder

data class GitHubUser(
    val login: String,
    val name: String,
    val avatarUrl: String,
    val publicRepos: Int,
    val privateRepos: Int
)

data class GitHubRepo(
    val id: Long,
    val name: String,
    val fullName: String,
    val ownerLogin: String,
    val description: String,
    val homepage: String,
    val isPrivate: Boolean,
    val defaultBranch: String,
    val htmlUrl: String,
    val hasPages: Boolean,
    val stars: Int,
    val updatedAt: String
)

data class GitHubPagesInfo(
    val htmlUrl: String,
    val status: String,
    val branch: String,
    val path: String
)

data class GitHubContentItem(
    val name: String,
    val path: String,
    val sha: String,
    val size: Long,
    val type: String
) {
    val isDir: Boolean get() = type == "dir"
}

data class GitHubWorkflow(
    val id: Long,
    val name: String,
    val path: String,
    val state: String
)

data class GitHubWorkflowRun(
    val id: Long,
    val name: String,
    val status: String,
    val conclusion: String,
    val headBranch: String,
    val htmlUrl: String,
    val createdAt: String
)

data class GitHubReleaseAsset(
    val id: Long,
    val name: String,
    val size: Long,
    val browserDownloadUrl: String,
    val apiUrl: String
)

data class GitHubRelease(
    val id: Long,
    val tagName: String,
    val name: String,
    val publishedAt: String,
    val htmlUrl: String,
    val assets: List<GitHubReleaseAsset>
)

data class UploadFileItem(
    val relativePath: String,
    val bytes: ByteArray
)

object GitHubFormatters {
    fun encodeRepoPath(path: String): String {
        val trimmed = path.trim().trim('/')
        if (trimmed.isEmpty()) return ""
        return trimmed.split("/")
            .filter { it.isNotEmpty() }
            .joinToString("/") { segment ->
                URLEncoder.encode(segment, "UTF-8").replace("+", "%20")
            }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format("%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format("%.1f MB", mb)
    }

    fun isLikelyTextFile(fileName: String, bytes: ByteArray): Boolean {
        if (bytes.size > 512 * 1024) return false
        val lower = fileName.lowercase()
        val binaryExts = listOf(".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico", ".apk", ".zip", ".jar", ".pdf", ".mp3", ".mp4", ".ttf", ".woff", ".woff2")
        if (binaryExts.any { lower.endsWith(it) }) return false
        val checkLen = minOf(bytes.size, 1024)
        for (i in 0 until checkLen) {
            if (bytes[i] == 0.toByte()) return false
        }
        return true
    }
}
