package de.mm20.launcher2.b2m

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import java.io.File
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

data class B2mStatus(
    val syncing: Boolean = false,
    val error: String? = null,
    val lastSyncAt: Long = 0L,
    val rootAvailable: Boolean? = null,
    val lockMessage: String? = null,
    val lastAction: String? = null,
)

data class B2mUpdateResult(
    val ok: Boolean,
    val available: Boolean = false,
    val installed: Boolean = false,
    val message: String,
    val tag: String? = null,
    val url: String? = null,
)

class B2mRepository(
    private val context: Context,
    private val configStore: B2mConfigStore,
    private val api: B2mApi,
    private val root: B2mRoot,
    private val themeManager: B2mThemeManager,
    private val notifier: B2mNotifier,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateMutex = Mutex()
    private val syncing = AtomicBoolean(false)
    private val cacheFile = File(context.filesDir, "b2m-sync-cache.json")

    private val _state = MutableStateFlow(readCache())
    val state: StateFlow<B2mSync?> = _state.asStateFlow()

    private val _status = MutableStateFlow(
        B2mStatus(
            error = configStore.current().lastSyncError,
            lastSyncAt = configStore.current().lastSyncAt,
        )
    )
    val status: StateFlow<B2mStatus> = _status.asStateFlow()

    val config: StateFlow<B2mConfig> = configStore.config

    suspend fun refresh(): Boolean {
        val initialConfig = configStore.current()
        if (!initialConfig.syncEnabled) {
            _status.value = _status.value.copy(error = "Background sync is disabled")
            return false
        }
        if (!initialConfig.configured) {
            _status.value = _status.value.copy(error = "No B2M server configured")
            return false
        }
        if (!syncing.compareAndSet(false, true)) return false

        _status.value = _status.value.copy(syncing = true, error = null)
        return try {
            val config = configStore.current()
            val sync = api.fetchSync(config)
            val freshTheme = runCatching { api.fetchTheme(config) }.getOrNull()
            val merged = sync.copy(theme = freshTheme ?: sync.theme)
            _state.value = merged
            writeCache(merged)

            runCatching { themeManager.apply(merged.theme, config) }

            val previousLocked = configStore.current().lastLocked
            val firstSync = configStore.current().lastSyncAt == 0L
            val lockOutcome = runCatching {
                root.applyLock(merged.locked, configStore.current())
            }.getOrElse {
                B2mLockOutcome(
                    rootAvailable = false,
                    locked = false,
                    message = it.message ?: "Root blocker failed",
                )
            }

            deliverNotifications(merged, config, firstSync, previousLocked)

            configStore.recordSyncSuccess(merged.locked)
            _status.value = B2mStatus(
                syncing = false,
                error = null,
                lastSyncAt = System.currentTimeMillis(),
                rootAvailable = lockOutcome.rootAvailable,
                lockMessage = lockOutcome.message,
            )
            B2mScheduler.ensureScheduled(context)
            true
        } catch (e: Exception) {
            val message = e.message ?: "B2M sync failed"
            configStore.recordSyncFailure(message)
            _status.value = _status.value.copy(
                syncing = false,
                error = message,
                lastSyncAt = System.currentTimeMillis(),
            )
            false
        } finally {
            syncing.set(false)
        }
    }

    fun refreshIfStale(minAgeMs: Long = 2L * 60L * 1000L) {
        val config = configStore.current()
        if (!config.syncEnabled || !config.configured) return
        if (System.currentTimeMillis() - config.lastSyncAt < minAgeMs) return
        if (syncing.get()) return
        scope.launch { refresh() }
    }

    fun requestRefresh() {
        scope.launch { refresh() }
    }

    fun requestLockReconcile() {
        scope.launch {
            val config = configStore.current()
            val outcome = root.applyLock(config.lastLocked, config)
            _status.value = _status.value.copy(
                rootAvailable = outcome.rootAvailable,
                lockMessage = outcome.message,
            )
        }
    }

    fun emergencyUnlock() {
        scope.launch {
            val outcome = root.emergencyUnlock()
            notifier.notifyEmergencyUnlocked()
            _status.value = _status.value.copy(
                rootAvailable = outcome.rootAvailable,
                lockMessage = outcome.message,
                lastAction = outcome.message,
            )
        }
    }

    fun resumeLocking() {
        configStore.clearEmergencyUnlock()
        scope.launch {
            val config = configStore.current()
            val outcome = root.applyLock(config.lastLocked, config)
            _status.value = _status.value.copy(
                rootAvailable = outcome.rootAvailable,
                lockMessage = outcome.message,
                lastAction = "Locking resumed",
            )
        }
    }

    fun checkRoot(onResult: (Boolean) -> Unit) {
        scope.launch {
            val available = runCatching { root.hasRoot() }.getOrDefault(false)
            _status.value = _status.value.copy(rootAvailable = available)
            onResult(available)
        }
    }

    suspend fun testRoot(): Boolean {
        val available = runCatching { root.hasRoot() }.getOrDefault(false)
        _status.value = _status.value.copy(rootAvailable = available)
        return available
    }

    suspend fun checkForUpdates(installSilently: Boolean): B2mUpdateResult = updateMutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val release = api.fetchLatestRelease()
                val asset = api.candidateApkAsset(release)
                    ?: return@withContext B2mUpdateResult(
                        ok = false,
                        message = "The latest GitHub release has no APK attached",
                        tag = release.tag,
                        url = release.htmlUrl,
                    )
                val (installedCode, installedAt) = installedVersion()
                val newer = isNewer(release, installedAt)
                if (!newer) {
                    return@withContext B2mUpdateResult(
                        ok = true,
                        available = false,
                        message = "You are already on the latest build (${release.tag})",
                        tag = release.tag,
                        url = release.htmlUrl,
                    )
                }
                if (!installSilently) {
                    return@withContext B2mUpdateResult(
                        ok = true,
                        available = true,
                        message = "${release.tag} is available",
                        tag = release.tag,
                        url = release.htmlUrl,
                    )
                }

                val apk = api.downloadApk(
                    asset.downloadUrl,
                    File(context.cacheDir, "b2m-update.apk"),
                )
                val archiveCode = packageArchiveVersionCode(apk)
                if (archiveCode in 1..installedCode) {
                    apk.delete()
                    return@withContext B2mUpdateResult(
                        ok = true,
                        available = false,
                        message = "Downloaded build is not newer (${release.tag})",
                        tag = release.tag,
                        url = release.htmlUrl,
                    )
                }

                val install = root.installApk(apk)
                if (install.ok) {
                    return@withContext B2mUpdateResult(
                        ok = true,
                        available = true,
                        installed = true,
                        message = "Installed ${release.tag} silently",
                        tag = release.tag,
                        url = release.htmlUrl,
                    )
                }
                val opened = root.openInstaller(apk)
                B2mUpdateResult(
                    ok = false,
                    available = true,
                    message = if (opened) {
                        "Root install failed, opened the system installer instead"
                    } else {
                        "Update failed: ${install.output.take(160)}"
                    },
                    tag = release.tag,
                    url = release.htmlUrl,
                )
            } catch (e: Exception) {
                B2mUpdateResult(
                    ok = false,
                    message = e.message ?: "Update check failed",
                )
            }
        }
    }

    suspend fun autoCheckForUpdates() {
        val config = configStore.current()
        if (!config.autoUpdateCheck) return
        val now = System.currentTimeMillis()
        if (now - configStore.getLastUpdateCheck() < UPDATE_CHECK_INTERVAL_MS) return
        configStore.setLastUpdateCheck(now)
        try {
            val release = api.fetchLatestRelease()
            val (_, installedAt) = installedVersion()
            if (isNewer(release, installedAt)) {
                notifier.notifyUpdate(config, release.tag, release.htmlUrl)
            }
        } catch (_: Exception) {
            // A failed update check must not spam the notification shade.
        }
    }

    private fun deliverNotifications(
        sync: B2mSync,
        config: B2mConfig,
        firstSync: Boolean,
        previousLocked: Boolean,
    ) {
        val events = sync.notifications.events
        val seen = configStore.getSeenEventIds()
        val seedOnly = firstSync || seen.isEmpty()
        if (config.notificationsEnabled) {
            if (!seedOnly) {
                val fresh = events.filter { it.id.toString() !in seen }
                notifier.notifyEvents(config, fresh)
                if (sync.locked != previousLocked) {
                    notifier.notifyLocked(
                        config,
                        sync.locked,
                        configStore.getSuspendedPackages().size,
                    )
                }
            }
        }
        configStore.setSeenEventIds((seen + events.map { it.id.toString() }).toSet())
    }

    private fun readCache(): B2mSync? {
        if (!cacheFile.exists()) return null
        return runCatching {
            B2mJson.decodeFromString(B2mSync.serializer(), cacheFile.readText())
        }.getOrNull()
    }

    private fun writeCache(sync: B2mSync) {
        runCatching {
            val temp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
            temp.writeText(B2mJson.encodeToString(B2mSync.serializer(), sync))
            if (!temp.renameTo(cacheFile)) {
                cacheFile.writeText(B2mJson.encodeToString(B2mSync.serializer(), sync))
                temp.delete()
            }
        }
    }

    private fun installedVersion(): Pair<Long, Long> {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
        return code to info.lastUpdateTime
    }

    private fun packageArchiveVersionCode(file: File): Long {
        val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            ?: return 0L
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            info.versionCode.toLong()
        }
    }

    private fun isNewer(release: GithubRelease, installedAt: Long): Boolean {
        if (release.publishedAt.isBlank()) return true
        return try {
            Instant.parse(release.publishedAt).toEpochMilli() > installedAt
        } catch (_: Exception) {
            true
        }
    }

    companion object {
        private const val UPDATE_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L
    }
}
