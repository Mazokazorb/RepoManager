package com.mazokazorb.repomanager

import com.mazokazorb.repomanager.data.GitHubFormatters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GitHubHelpersTest {
    @Test
    fun encodeRepoPath_preservesSlashesAndEncodesSpaces() {
        assertEquals("src/my%20file/index.html", GitHubFormatters.encodeRepoPath("/src/my file/index.html/"))
        assertEquals("", GitHubFormatters.encodeRepoPath("///"))
    }

    @Test
    fun formatBytes_formatsReadableUnits() {
        assertEquals("512 B", GitHubFormatters.formatBytes(512))
        assertEquals("2.0 KB", GitHubFormatters.formatBytes(2048))
    }

    @Test
    fun isLikelyTextFile_detectsBinaryAndText() {
        assertTrue(GitHubFormatters.isLikelyTextFile("index.html", "<html></html>".toByteArray()))
        assertFalse(GitHubFormatters.isLikelyTextFile("app-debug.apk", byteArrayOf(1, 2, 3)))
        assertFalse(GitHubFormatters.isLikelyTextFile("data.bin", byteArrayOf(65, 0, 66)))
    }
}
