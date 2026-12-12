package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "bulk_handling_prefs")

class ThemePreferences(private val context: Context) {
    private val darkModeKey = booleanPreferencesKey("dark_mode")
    private val activeWorkspaceIdKey = stringPreferencesKey("active_workspace_id")

    val isDarkMode: Flow<Boolean?> = context.dataStore.data.map { prefs ->
        prefs[darkModeKey]
    }

    val savedWorkspaceId: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[activeWorkspaceIdKey]
    }

    suspend fun setDarkMode(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[darkModeKey] = enabled
        }
    }

    suspend fun setActiveWorkspaceId(workspaceId: String?) {
        context.dataStore.edit { prefs ->
            if (workspaceId.isNullOrBlank()) {
                prefs.remove(activeWorkspaceIdKey)
            } else {
                prefs[activeWorkspaceIdKey] = workspaceId
            }
        }
    }
}
