package com.mazokazorb.repomanager.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.mazokazorb.repomanager.data.UploadFileItem

object FilePickerUtils {
    fun readUrisAsFiles(context: Context, uris: List<Uri>): List<UploadFileItem> {
        val result = mutableListOf<UploadFileItem>()
        for (uri in uris) {
            val name = getDisplayName(context, uri) ?: continue
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: continue
            result.add(UploadFileItem(name, bytes))
        }
        return result
    }

    fun readTreeAsFiles(context: Context, treeUri: Uri): List<UploadFileItem> {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: return emptyList()
        val result = mutableListOf<UploadFileItem>()
        fun walk(dir: DocumentFile, prefix: String) {
            for (child in dir.listFiles()) {
                val name = child.name ?: continue
                if (name == ".git" || name == "node_modules") continue
                val path = if (prefix.isEmpty()) name else "$prefix/$name"
                if (child.isDirectory) {
                    walk(child, path)
                } else if (child.isFile) {
                    val bytes = context.contentResolver.openInputStream(child.uri)?.use { it.readBytes() }
                    if (bytes != null) {
                        result.add(UploadFileItem(path, bytes))
                    }
                }
            }
        }
        walk(root, "")
        return result
    }

    private fun getDisplayName(context: Context, uri: Uri): String? {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return cursor.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
