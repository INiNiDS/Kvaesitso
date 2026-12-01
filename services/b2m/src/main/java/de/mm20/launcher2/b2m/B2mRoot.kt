package de.mm20.launcher2.b2m

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class B2mRootResult(
    val ok: Boolean,
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false,
)

data class B2mLockOutcome(
    val rootAvailable: Boolean,
    val locked: Boolean,
    val suspended: Int = 0,
    val unsuspended: Int = 0,
    val failed: Int = 0,
    val message: String? = null,
)

/**
 * Root-backed freezer for procrastination apps.
 *
 * Protected packages are filtered twice: in the picker UI and again right
 * before a shell command is executed. A stale selection can therefore never
 * freeze Settings, the dialer, SMS, the launcher itself or a root manager.
 */
class B2mRoot(
    private val context: Context,
    private val configStore: B2mConfigStore,
) {
    private val mutex = Mutex()

    @Volatile
    private var protectedCache: Set<String> = emptySet()

    @Volatile
    private var protectedCacheAt: Long = 0L

    suspend fun hasRoot(): Boolean = withContext(Dispatchers.IO) {
        val result = runRoot("id")
        result.ok && result.output.contains("uid=0")
    }

    fun isProtected(packageName: String): Boolean {
        if (packageName.isBlank()) return true
        if (packageName == context.packageName) return true
        return protectedPackages().contains(packageName)
    }

    fun sanitize(packages: Set<String>): Set<String> {
        return packages.filter { it.isSafePackageName() && !isProtected(it) }.toSet()
    }

    suspend fun applyLock(
        serverLocked: Boolean,
        config: B2mConfig,
    ): B2mLockOutcome = mutex.withLock {
        val selected = sanitize(config.blockedPackages)
        if (selected != config.blockedPackages) {
            configStore.setBlockedPackages(selected)
        }

        val lastSuspended = configStore.getSuspendedPackages()
        val emergency = config.emergencyUnlockUntil > System.currentTimeMillis()
        val shouldLock = serverLocked && config.rootLockEnabled && !emergency

        if (!shouldLock) {
            if (lastSuspended.isEmpty()) {
                return@withLock B2mLockOutcome(
                    rootAvailable = true,
                    locked = false,
                    message = when {
                        emergency -> "Emergency unlock is active"
                        !config.rootLockEnabled -> "Root blocker is disabled"
                        else -> null
                    },
                )
            }
            val result = unsuspendInternal(lastSuspended)
            configStore.setSuspendedPackages(result.remaining)
            return@withLock B2mLockOutcome(
                rootAvailable = result.rootAvailable,
                locked = false,
                unsuspended = result.changed,
                failed = result.remaining.size,
                message = when {
                    !result.rootAvailable -> "Root access denied — apps were left unchanged"
                    emergency -> "Emergency unlock released ${result.changed} app(s)"
                    else -> null
                },
            )
        }

        if (selected.isEmpty()) {
            return@withLock B2mLockOutcome(
                rootAvailable = true,
                locked = false,
                message = "No apps selected for the B2M blocker",
            )
        }

        val rootCheck = runRoot("id")
        val rootAvailable = rootCheck.ok && rootCheck.output.contains("uid=0")
        if (!rootAvailable) {
            return@withLock B2mLockOutcome(
                rootAvailable = false,
                locked = false,
                failed = selected.size,
                message = "Root access denied — the B2M blocker could not freeze apps",
            )
        }

        val toUnsuspend = lastSuspended - selected
        val toSuspend = selected - lastSuspended
        var suspended = 0
        var unsuspended = 0
        var failed = 0
        val stillSuspended = lastSuspended.toMutableSet()

        for (pkg in toUnsuspend) {
            if (unsuspendPackage(pkg).ok) {
                stillSuspended.remove(pkg)
                unsuspended++
            } else {
                failed++
            }
        }
        for (pkg in toSuspend) {
            if (suspendPackage(pkg).ok) {
                stillSuspended.add(pkg)
                suspended++
            } else {
                failed++
            }
        }

        configStore.setSuspendedPackages(stillSuspended)

        return@withLock B2mLockOutcome(
            rootAvailable = true,
            locked = true,
            suspended = suspended,
            unsuspended = unsuspended,
            failed = failed,
            message = if (failed > 0) "$failed app(s) could not be frozen" else null,
        )
    }

    suspend fun emergencyUnlock(): B2mLockOutcome = mutex.withLock {
        configStore.setEmergencyUnlockUntil(System.currentTimeMillis() + EMERGENCY_UNLOCK_MS)
        val suspended = configStore.getSuspendedPackages()
        if (suspended.isEmpty()) {
            return@withLock B2mLockOutcome(
                rootAvailable = true,
                locked = false,
                message = "Emergency unlock is active. No frozen apps.",
            )
        }
        val result = unsuspendInternal(suspended)
        configStore.setSuspendedPackages(result.remaining)
        return@withLock B2mLockOutcome(
            rootAvailable = result.rootAvailable,
            locked = false,
            unsuspended = result.changed,
            failed = result.remaining.size,
            message = if (result.rootAvailable) {
                "Emergency unlock released ${result.changed} app(s) for 4 hours"
            } else {
                "Root access denied — open the emergency settings and re-check root"
            },
        )
    }

    suspend fun installApk(apk: File): B2mRootResult = withContext(Dispatchers.IO) {
        if (!apk.exists()) return@withContext B2mRootResult(false, -1, "APK file is missing")
        val remote = "/data/local/tmp/b2m-update.apk"
        val quotedSource = apk.absolutePath.replace("'", "")
        runRoot(
            "cp '$quotedSource' '$remote' && chmod 644 '$remote' && " +
                "pm install -r '$remote'; rc=\$?; rm -f '$remote'; exit \$rc"
        )
    }

    fun openInstaller(apk: File): Boolean {
        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apk,
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    private data class UnsuspendResult(
        val rootAvailable: Boolean,
        val changed: Int,
        val remaining: Set<String>,
    )

    private fun unsuspendInternal(packages: Set<String>): UnsuspendResult {
        var changed = 0
        val remaining = mutableSetOf<String>()
        var rootAvailable = true
        for (pkg in packages) {
            val result = unsuspendPackage(pkg)
            if (result.ok) {
                changed++
            } else {
                if (result.output.contains("Permission denied") || result.output.contains("not found")) {
                    rootAvailable = false
                }
                remaining.add(pkg)
            }
        }
        return UnsuspendResult(rootAvailable, changed, remaining)
    }

    private fun suspendPackage(packageName: String): B2mRootResult {
        if (!packageName.isSafePackageName() || isProtected(packageName)) {
            return B2mRootResult(false, -1, "Protected package")
        }
        val primary = runRoot("cmd package suspend --user 0 $packageName")
        if (primary.ok && !primary.output.contains("Error", ignoreCase = true)) {
            return primary
        }
        return runRoot("pm suspend --user 0 $packageName")
    }

    private fun unsuspendPackage(packageName: String): B2mRootResult {
        if (!packageName.isSafePackageName()) {
            return B2mRootResult(false, -1, "Invalid package name")
        }
        val primary = runRoot("cmd package unsuspend --user 0 $packageName")
        if (primary.ok && !primary.output.contains("Error", ignoreCase = true)) {
            return primary
        }
        return runRoot("pm unsuspend --user 0 $packageName")
    }

    private fun runRoot(command: String, timeoutSeconds: Long = 25L): B2mRootResult {
        val capture = File.createTempFile("b2m-su-", ".log", context.cacheDir)
        var process: Process? = null
        return try {
            val started = ProcessBuilder("su", "-c", command)
                .redirectErrorStream(true)
                .redirectOutput(capture)
                .start()
            process = started
            val finished = started.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                started.destroyForcibly()
                B2mRootResult(false, -1, "Root command timed out", timedOut = true)
            } else {
                val exit = started.exitValue()
                val output = runCatching { capture.readText().trim() }.getOrDefault("")
                B2mRootResult(exit == 0, exit, output)
            }
        } catch (e: Exception) {
            B2mRootResult(false, -1, e.message ?: "su is not available")
        } finally {
            process?.destroy()
            capture.delete()
        }
    }

    private fun protectedPackages(): Set<String> {
        val now = System.currentTimeMillis()
        if (now - protectedCacheAt < 60_000L && protectedCache.isNotEmpty()) {
            return protectedCache
        }
        val result = HARD_PROTECTED.toMutableSet()
        result += context.packageName
        val pm = context.packageManager
        try {
            val dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
            if (!dialer.isNullOrBlank()) result += dialer
            val sms = Telephony.Sms.getDefaultSmsPackage(context)
            if (!sms.isNullOrBlank()) result += sms
        } catch (_: Exception) {
            // Not a phone, or the ROM does not expose a default dialer.
        }
        try {
            for (app in pm.getInstalledApplications(0)) {
                val flags = app.flags
                if (flags and ApplicationInfo.FLAG_SYSTEM != 0 ||
                    flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP != 0
                ) {
                    result += app.packageName
                }
                val lower = app.packageName.lowercase()
                if (lower.contains("kernelsu") ||
                    lower.contains("ksunext") ||
                    lower.contains("magisk") ||
                    lower.contains("apatch") ||
                    lower.contains("superuser") ||
                    lower.contains("mmrl")
                ) {
                    result += app.packageName
                }
            }
        } catch (_: PackageManager.NameNotFoundException) {
            // Ignore; the hard list still protects the critical apps.
        } catch (_: Exception) {
            // Ignore package manager hiccups.
        }
        protectedCache = result
        protectedCacheAt = now
        return result
    }

    companion object {
        private const val EMERGENCY_UNLOCK_MS = 4L * 60L * 60L * 1000L

        private val HARD_PROTECTED = setOf(
            "android",
            "com.android.systemui",
            "com.android.settings",
            "com.android.shell",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.incallui",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.mms",
            "com.android.messaging",
            "com.google.android.apps.messaging",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.inputmethod.latin",
            "com.google.android.inputmethod.latin",
            "me.weishu.kernelsu",
            "com.rifsxd.ksunext",
            "me.rifsxd.ksunext",
            "com.topjohnwu.magisk",
            "io.github.vvb2060.magisk",
            "com.dergoogler.mmrl",
            "org.lsposed.manager",
        )

        private val PACKAGE_PATTERN = Regex("^[A-Za-z0-9_][A-Za-z0-9_.]*$")

        fun String.isSafePackageName(): Boolean =
            length in 2..200 && PACKAGE_PATTERN.matches(this) && contains('.')
    }
}
