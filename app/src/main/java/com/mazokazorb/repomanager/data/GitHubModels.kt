package com.mazokazorb.repomanager.data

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

data class UploadFileItem(
    val relativePath: String,
    val bytes: ByteArray
)
