package com.mazokazorb.repomanager.data

import android.content.Context

class TokenStore(context: Context) {
    private val prefs = context.getSharedPreferences("github_prefs", Context.MODE_PRIVATE)

    fun saveToken(token: String) {
        prefs.edit().putString("pat_token", token.trim()).apply()
    }

    fun getToken(): String? {
        return prefs.getString("pat_token", null)?.takeIf { it.isNotBlank() }
    }

    fun clearToken() {
        prefs.edit().remove("pat_token").apply()
    }
}
