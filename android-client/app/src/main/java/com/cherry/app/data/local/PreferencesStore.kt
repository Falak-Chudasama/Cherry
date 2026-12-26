package com.cherry.app.data.local

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

class PreferencesStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("cherry_prefs", Context.MODE_PRIVATE)

    val clientId: String
        get() {
            val existing = prefs.getString(KEY_CLIENT_ID, null)
            if (!existing.isNullOrBlank()) return existing
            val generated = "android-${UUID.randomUUID().toString().take(8)}"
            prefs.edit().putString(KEY_CLIENT_ID, generated).apply()
            return generated
        }

    private val _serverUrl = MutableStateFlow(
        prefs.getString(KEY_SERVER_URL, DEFAULT_SERVER_URL) ?: DEFAULT_SERVER_URL
    )
    val serverUrl: StateFlow<String> = _serverUrl.asStateFlow()

    private val _isDarkMode = MutableStateFlow(prefs.getBoolean(KEY_DARK_MODE, true))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _soundEnabled = MutableStateFlow(prefs.getBoolean(KEY_SOUND_ENABLED, true))
    val soundEnabled: StateFlow<Boolean> = _soundEnabled.asStateFlow()

    private val _lastSyncAt = MutableStateFlow(prefs.getString(KEY_LAST_SYNC_AT, null))
    val lastSyncAt: StateFlow<String?> = _lastSyncAt.asStateFlow()

    private val _lastSyncStatus = MutableStateFlow(prefs.getString(KEY_LAST_SYNC_STATUS, "Never synced") ?: "Never synced")
    val lastSyncStatus: StateFlow<String> = _lastSyncStatus.asStateFlow()

    private val _quarterJpLimit = MutableStateFlow(prefs.getFloat(KEY_QUARTER_JP_LIMIT, 50f).toDouble())
    val quarterJpLimit: StateFlow<Double> = _quarterJpLimit.asStateFlow()

    private val _surplusJpLimit = MutableStateFlow(prefs.getFloat(KEY_SURPLUS_JP_LIMIT, 20f).toDouble())
    val surplusJpLimit: StateFlow<Double> = _surplusJpLimit.asStateFlow()

    private val _syncConnected = MutableStateFlow(false)
    val syncConnected: StateFlow<Boolean> = _syncConnected.asStateFlow()

    fun setServerUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        prefs.edit().putString(KEY_SERVER_URL, clean).apply()
        _serverUrl.value = clean
    }

    fun setDarkMode(dark: Boolean) {
        prefs.edit().putBoolean(KEY_DARK_MODE, dark).apply()
        _isDarkMode.value = dark
    }

    fun setSoundEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SOUND_ENABLED, enabled).apply()
        _soundEnabled.value = enabled
    }

    fun setSyncState(connected: Boolean, status: String, syncedAtIso: String? = null) {
        val editor = prefs.edit().putString(KEY_LAST_SYNC_STATUS, status)
        if (syncedAtIso != null) {
            editor.putString(KEY_LAST_SYNC_AT, syncedAtIso)
            _lastSyncAt.value = syncedAtIso
        }
        editor.apply()
        _syncConnected.value = connected
        _lastSyncStatus.value = status
    }

    fun setJpLimits(quarterLimit: Double, surplusLimit: Double) {
        prefs.edit()
            .putFloat(KEY_QUARTER_JP_LIMIT, quarterLimit.toFloat())
            .putFloat(KEY_SURPLUS_JP_LIMIT, surplusLimit.toFloat())
            .apply()
        _quarterJpLimit.value = quarterLimit
        _surplusJpLimit.value = surplusLimit
    }

    companion object {
        const val DEFAULT_SERVER_URL = "https://leopard.tail067772.ts.net:8441"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_DARK_MODE = "dark_mode"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_QUARTER_JP_LIMIT = "quarter_jp_limit"
        private const val KEY_SURPLUS_JP_LIMIT = "surplus_jp_limit"
    }
}
