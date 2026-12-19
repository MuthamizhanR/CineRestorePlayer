package com.cinerestore.player.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.cineDataStore: DataStore<Preferences> by preferencesDataStore(name = "cinerestore_prefs")

class PlaybackHistoryStore(private val context: Context) {

    private fun posKey(uri: String) = longPreferencesKey("pos_${uri.hashCode()}")
    private val lastPresetKey = stringPreferencesKey("last_preset")
    private val recentStreamsKey = stringPreferencesKey("recent_streams")

    suspend fun savePosition(uri: String, positionMs: Long, durationMs: Long) {
        val safePos = if (durationMs > 0L && positionMs > durationMs - 3000L) 0L else positionMs.coerceAtLeast(0L)
        context.cineDataStore.edit { prefs ->
            prefs[posKey(uri)] = safePos
        }
    }

    suspend fun getPosition(uri: String): Long {
        return context.cineDataStore.data.first()[posKey(uri)] ?: 0L
    }

    suspend fun getAllPositions(uris: List<String>): Map<String, Long> {
        val prefs = context.cineDataStore.data.first()
        return uris.associateWith { uri -> prefs[posKey(uri)] ?: 0L }
    }

    suspend fun saveLastPreset(presetName: String) {
        context.cineDataStore.edit { it[lastPresetKey] = presetName }
    }

    val lastPresetFlow: Flow<String?> = context.cineDataStore.data.map { it[lastPresetKey] }

    suspend fun addRecentStream(url: String) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        context.cineDataStore.edit { prefs ->
            val current = (prefs[recentStreamsKey] ?: "")
                .split("\n")
                .filter { it.isNotBlank() && it != trimmed }
            val updated = (listOf(trimmed) + current).take(8).joinToString("\n")
            prefs[recentStreamsKey] = updated
        }
    }

    val recentStreamsFlow: Flow<List<String>> = context.cineDataStore.data.map { prefs ->
        (prefs[recentStreamsKey] ?: "").split("\n").filter { it.isNotBlank() }
    }
}
