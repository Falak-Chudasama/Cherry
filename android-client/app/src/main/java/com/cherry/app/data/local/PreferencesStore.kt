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

    private val _themeMode = MutableStateFlow(
        prefs.getString(KEY_THEME_MODE, THEME_SYSTEM) ?: THEME_SYSTEM
    )
    val themeMode: StateFlow<String> = _themeMode.asStateFlow()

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

    private val _clientPresenceSummary = MutableStateFlow(
        prefs.getString(KEY_CLIENT_PRESENCE_SUMMARY, null)
    )
    val clientPresenceSummary: StateFlow<String?> = _clientPresenceSummary.asStateFlow()

    val lastAppOpenSentDate: String?
        get() = prefs.getString(KEY_LAST_APP_OPEN_SENT_DATE, null)

    fun setLastAppOpenSentDate(dateStr: String) {
        prefs.edit().putString(KEY_LAST_APP_OPEN_SENT_DATE, dateStr).apply()
    }

    val lastReminderPurgePeriodId: String?
        get() = prefs.getString(KEY_LAST_REMINDER_PURGE_PERIOD_ID, null)

    fun setLastReminderPurgePeriodId(periodId: String) {
        prefs.edit().putString(KEY_LAST_REMINDER_PURGE_PERIOD_ID, periodId).apply()
    }

    fun setClientPresenceSummary(summary: String?) {
        prefs.edit().putString(KEY_CLIENT_PRESENCE_SUMMARY, summary).apply()
        _clientPresenceSummary.value = summary
    }

    private val _biometricLockoutUntilMs = MutableStateFlow(
        prefs.getLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, 0L)
    )
    val biometricLockoutUntilMs: StateFlow<Long> = _biometricLockoutUntilMs.asStateFlow()

    private val _biometricFailedAttempts = MutableStateFlow(
        prefs.getInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
    )
    val biometricFailedAttempts: StateFlow<Int> = _biometricFailedAttempts.asStateFlow()

    fun recordBiometricFailure(maxAttempts: Int = 5, lockoutMs: Long = 5 * 60_000L): Long {
        val next = _biometricFailedAttempts.value + 1
        return if (next >= maxAttempts) {
            val until = System.currentTimeMillis() + lockoutMs
            prefs.edit()
                .putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
                .putLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, until)
                .apply()
            _biometricFailedAttempts.value = 0
            _biometricLockoutUntilMs.value = until
            until
        } else {
            prefs.edit().putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, next).apply()
            _biometricFailedAttempts.value = next
            0L
        }
    }

    fun setBiometricLockoutUntil(untilMs: Long) {
        prefs.edit()
            .putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
            .putLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, untilMs)
            .apply()
        _biometricFailedAttempts.value = 0
        _biometricLockoutUntilMs.value = untilMs
    }

    fun clearBiometricLockout() {
        if (_biometricFailedAttempts.value == 0 && _biometricLockoutUntilMs.value == 0L) return
        prefs.edit()
            .putInt(KEY_BIOMETRIC_FAILED_ATTEMPTS, 0)
            .putLong(KEY_BIOMETRIC_LOCKOUT_UNTIL_MS, 0L)
            .apply()
        _biometricFailedAttempts.value = 0
        _biometricLockoutUntilMs.value = 0L
    }

    fun setServerUrl(url: String) {
        val clean = url.trim().trimEnd('/')
        prefs.edit().putString(KEY_SERVER_URL, clean).apply()
        _serverUrl.value = clean
    }

    fun setThemeMode(mode: String) {
        val clean = when (mode.lowercase()) {
            THEME_DARK -> THEME_DARK
            THEME_LIGHT -> THEME_LIGHT
            else -> THEME_SYSTEM
        }
        prefs.edit().putString(KEY_THEME_MODE, clean).apply()
        _themeMode.value = clean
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
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_SERVER_URL = "server_url"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_SOUND_ENABLED = "sound_enabled"
        private const val KEY_LAST_SYNC_AT = "last_sync_at"
        private const val KEY_LAST_SYNC_STATUS = "last_sync_status"
        private const val KEY_QUARTER_JP_LIMIT = "quarter_jp_limit"
        private const val KEY_SURPLUS_JP_LIMIT = "surplus_jp_limit"
        private const val KEY_BIOMETRIC_LOCKOUT_UNTIL_MS = "biometric_lockout_until_ms"
        private const val KEY_BIOMETRIC_FAILED_ATTEMPTS = "biometric_failed_attempts"
        private const val KEY_LAST_APP_OPEN_SENT_DATE = "last_app_open_sent_date"
        private const val KEY_LAST_REMINDER_PURGE_PERIOD_ID = "last_reminder_purge_period_id"
        private const val KEY_CLIENT_PRESENCE_SUMMARY = "client_presence_summary"
    }
}
