package de.mm20.launcher2.b2m

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class B2mConfig(
    val serverUrl: String = "",
    val token: String = "",
    val pin: String = "",
    val syncEnabled: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val applyTheme: Boolean = true,
    val applyWallpaper: Boolean = false,
    val rootLockEnabled: Boolean = true,
    val autoUpdateCheck: Boolean = true,
    val silentOta: Boolean = false,
    val blockedPackages: Set<String> = emptySet(),
    val emergencyUnlockUntil: Long = 0L,
    val lastSyncAt: Long = 0L,
    val lastSyncError: String? = null,
    val lastLocked: Boolean = false,
) {
    val configured: Boolean
        get() = serverUrl.isNotBlank()

    val emergencyActive: Boolean
        get() = emergencyUnlockUntil > System.currentTimeMillis()

    fun endpoint(path: String): String {
        val trimmed = path.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        val base = serverUrl.trim().trimEnd('/')
        val clean = trimmed.trimStart('/')
        return if (clean.isEmpty()) base else "$base/$clean"
    }

    fun webUrl(path: String? = null): String {
        val base = serverUrl.trim().trimEnd('/')
        if (path.isNullOrBlank()) return base
        if (path.startsWith("http://") || path.startsWith("https://")) return path
        return "$base/${path.trimStart('/')}"
    }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            var value = raw.trim()
            if (value.isEmpty()) return ""
            if (!value.startsWith("http://", true) && !value.startsWith("https://", true)) {
                value = "http://$value"
            }
            return value.trimEnd('/')
        }
    }
}

/**
 * Persisted configuration for the B2M integration.
 *
 * The token is stored in EncryptedSharedPreferences when the device supports
 * it. Rooted devices occasionally have broken keystores, so there is a plain
 * preferences fallback: a missing config would be worse than an unencrypted
 * LAN token.
 */
class B2mConfigStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences = openPreferences(appContext)
    private val _config = MutableStateFlow(loadConfig())

    val config: StateFlow<B2mConfig> = _config.asStateFlow()

    fun current(): B2mConfig {
        // Other components (for example the notification emergency action or a
        // WorkManager worker) can hold a different store instance. Reloading
        // from preferences keeps one process-wide view of the config.
        val persisted = loadConfig()
        if (persisted != _config.value) {
            _config.value = persisted
        }
        return persisted
    }

    fun update(block: (B2mConfig) -> B2mConfig) {
        synchronized(this) {
            val updated = block(loadConfig())
            persist(updated)
            _config.value = updated
        }
    }

    fun setServerUrl(url: String) = update { it.copy(serverUrl = B2mConfig.normalizeServerUrl(url)) }
    fun setToken(token: String) = update { it.copy(token = token.trim()) }
    fun setPin(pin: String) = update { it.copy(pin = pin.trim()) }
    fun setSyncEnabled(enabled: Boolean) = update { it.copy(syncEnabled = enabled) }
    fun setNotificationsEnabled(enabled: Boolean) = update { it.copy(notificationsEnabled = enabled) }
    fun setApplyTheme(enabled: Boolean) = update { it.copy(applyTheme = enabled) }
    fun setApplyWallpaper(enabled: Boolean) = update { it.copy(applyWallpaper = enabled) }
    fun setRootLockEnabled(enabled: Boolean) = update { it.copy(rootLockEnabled = enabled) }
    fun setAutoUpdateCheck(enabled: Boolean) = update { it.copy(autoUpdateCheck = enabled) }
    fun setSilentOta(enabled: Boolean) = update { it.copy(silentOta = enabled) }
    fun setBlockedPackages(packages: Set<String>) = update { it.copy(blockedPackages = packages) }

    fun setEmergencyUnlockUntil(timestamp: Long) = update {
        it.copy(emergencyUnlockUntil = timestamp)
    }

    fun clearEmergencyUnlock() = setEmergencyUnlockUntil(0L)

    fun recordSyncSuccess(locked: Boolean) = update {
        it.copy(
            lastSyncAt = System.currentTimeMillis(),
            lastSyncError = null,
            lastLocked = locked,
        )
    }

    fun recordSyncFailure(message: String) = update {
        it.copy(
            lastSyncAt = System.currentTimeMillis(),
            lastSyncError = message.take(240),
        )
    }

    fun getSeenEventIds(): Set<String> =
        prefs.getStringSet(KEY_SEEN_EVENTS, emptySet())?.toSet() ?: emptySet()

    fun setSeenEventIds(ids: Set<String>) {
        prefs.edit().putStringSet(KEY_SEEN_EVENTS, ids.toSet()).apply()
    }

    fun getSuspendedPackages(): Set<String> =
        prefs.getStringSet(KEY_SUSPENDED, emptySet())?.toSet() ?: emptySet()

    fun setSuspendedPackages(packages: Set<String>) {
        prefs.edit().putStringSet(KEY_SUSPENDED, packages.toSet()).apply()
    }

    fun getLastWallpaperKey(): String = prefs.getString(KEY_WALLPAPER, "") ?: ""

    fun setLastWallpaperKey(key: String) {
        prefs.edit().putString(KEY_WALLPAPER, key).apply()
    }

    fun getLastUpdateCheck(): Long = prefs.getLong(KEY_UPDATE_CHECK, 0L)

    fun setLastUpdateCheck(timestamp: Long) {
        prefs.edit().putLong(KEY_UPDATE_CHECK, timestamp).apply()
    }

    private fun loadConfig(): B2mConfig = B2mConfig(
        serverUrl = prefs.getString(KEY_URL, "") ?: "",
        token = prefs.getString(KEY_TOKEN, "") ?: "",
        pin = prefs.getString(KEY_PIN, "") ?: "",
        syncEnabled = prefs.getBoolean(KEY_SYNC, true),
        notificationsEnabled = prefs.getBoolean(KEY_NOTIFICATIONS, true),
        applyTheme = prefs.getBoolean(KEY_THEME, true),
        applyWallpaper = prefs.getBoolean(KEY_WALLPAPER_ENABLED, false),
        rootLockEnabled = prefs.getBoolean(KEY_ROOT_LOCK, true),
        autoUpdateCheck = prefs.getBoolean(KEY_AUTO_UPDATE, true),
        silentOta = prefs.getBoolean(KEY_SILENT_OTA, false),
        blockedPackages = prefs.getStringSet(KEY_BLOCKED, emptySet())?.toSet() ?: emptySet(),
        emergencyUnlockUntil = prefs.getLong(KEY_EMERGENCY, 0L),
        lastSyncAt = prefs.getLong(KEY_LAST_SYNC, 0L),
        lastSyncError = prefs.getString(KEY_LAST_ERROR, null),
        lastLocked = prefs.getBoolean(KEY_LAST_LOCKED, false),
    )

    private fun persist(config: B2mConfig) {
        prefs.edit()
            .putString(KEY_URL, config.serverUrl)
            .putString(KEY_TOKEN, config.token)
            .putString(KEY_PIN, config.pin)
            .putBoolean(KEY_SYNC, config.syncEnabled)
            .putBoolean(KEY_NOTIFICATIONS, config.notificationsEnabled)
            .putBoolean(KEY_THEME, config.applyTheme)
            .putBoolean(KEY_WALLPAPER_ENABLED, config.applyWallpaper)
            .putBoolean(KEY_ROOT_LOCK, config.rootLockEnabled)
            .putBoolean(KEY_AUTO_UPDATE, config.autoUpdateCheck)
            .putBoolean(KEY_SILENT_OTA, config.silentOta)
            .putStringSet(KEY_BLOCKED, config.blockedPackages.toSet())
            .putLong(KEY_EMERGENCY, config.emergencyUnlockUntil)
            .putLong(KEY_LAST_SYNC, config.lastSyncAt)
            .putString(KEY_LAST_ERROR, config.lastSyncError)
            .putBoolean(KEY_LAST_LOCKED, config.lastLocked)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "b2m_config"
        private const val SECURE_PREFS_NAME = "b2m_secure_config"

        private const val KEY_URL = "server_url"
        private const val KEY_TOKEN = "token"
        private const val KEY_PIN = "pin"
        private const val KEY_SYNC = "sync_enabled"
        private const val KEY_NOTIFICATIONS = "notifications"
        private const val KEY_THEME = "apply_theme"
        private const val KEY_WALLPAPER_ENABLED = "apply_wallpaper"
        private const val KEY_ROOT_LOCK = "root_lock"
        private const val KEY_AUTO_UPDATE = "auto_update"
        private const val KEY_SILENT_OTA = "silent_ota"
        private const val KEY_BLOCKED = "blocked_packages"
        private const val KEY_EMERGENCY = "emergency_until"
        private const val KEY_LAST_SYNC = "last_sync"
        private const val KEY_LAST_ERROR = "last_error"
        private const val KEY_LAST_LOCKED = "last_locked"
        private const val KEY_SEEN_EVENTS = "seen_events"
        private const val KEY_SUSPENDED = "suspended_packages"
        private const val KEY_WALLPAPER = "wallpaper_key"
        private const val KEY_UPDATE_CHECK = "last_update_check"

        private fun openPreferences(context: Context): SharedPreferences {
            return try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    SECURE_PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                )
            } catch (_: Throwable) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
        }
    }
}
