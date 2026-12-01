package de.mm20.launcher2.ui.settings.b2m

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavKey
import de.mm20.launcher2.b2m.B2mTheme
import de.mm20.launcher2.b2m.toPreview
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import de.mm20.launcher2.ui.component.preferences.SwitchPreference
import de.mm20.launcher2.ui.component.preferences.TextPreference
import de.mm20.launcher2.ui.locals.LocalBackStack
import kotlinx.serialization.Serializable
import android.text.format.DateFormat
import java.util.Date

@Serializable
data object B2mSettingsRoute : NavKey

@Serializable
data object B2mBlockedAppsRoute : NavKey

@Composable
fun B2mSettingsScreen() {
    val viewModel: B2mSettingsScreenVM = viewModel()
    val context = LocalContext.current
    val backStack = LocalBackStack.current

    val config by viewModel.config.collectAsState()
    val status by viewModel.status.collectAsState()
    val sync by viewModel.sync.collectAsState()
    val updateMessage by viewModel.updateMessage.collectAsState()
    val updateBusy by viewModel.updateBusy.collectAsState()
    val rootMessage by viewModel.rootMessage.collectAsState()

    val timeFormat = remember { DateFormat.getTimeFormat(context) }
    val dateFormat = remember { DateFormat.getMediumDateFormat(context) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val lastSyncText = if (config.lastSyncAt <= 0L) {
        "Never"
    } else {
        "${dateFormat.format(Date(config.lastSyncAt))} ${timeFormat.format(Date(config.lastSyncAt))}"
    }

    val syncStatus = when {
        status.syncing -> "Syncing…"
        status.error != null -> status.error!!
        else -> "Last sync: $lastSyncText"
    }

    val lockStatus = when {
        !config.configured -> "Configure a server to enable the focus lock"
        config.emergencyActive -> "EMERGENCY UNLOCK ACTIVE"
        sync?.locked == true -> "Locked · ${sync?.lock?.reasons?.firstOrNull() ?: "finish today's plan"}"
        sync == null -> "No snapshot yet"
        else -> "Unlocked · today's plan is complete"
    }

    PreferenceScreen(title = "B2M") {
        item {
            PreferenceCategory("B2M server") {
                TextPreference(
                    title = "Server URL",
                    value = config.serverUrl,
                    summary = config.serverUrl.ifBlank { "http://192.168.1.10:3000" },
                    placeholder = "https://your-b2m-server",
                    onValueChanged = { viewModel.setServerUrl(it, context) },
                )
                TextPreference(
                    title = "Launcher token",
                    value = config.token,
                    summary = if (config.token.isBlank()) {
                        "Not set — only needed when LAUNCHER_TOKEN is configured"
                    } else {
                        "•••••••• (${config.token.length} characters)"
                    },
                    onValueChanged = { viewModel.setToken(it) },
                )
                TextPreference(
                    title = "App PIN",
                    value = config.pin,
                    summary = if (config.pin.isBlank()) {
                        "Used to sign in automatically in the B2M WebView"
                    } else {
                        "•••••••• (${config.pin.length} characters)"
                    },
                    onValueChanged = { viewModel.setPin(it) },
                )
                SwitchPreference(
                    title = "Background sync",
                    summary = "Polls /api/launcher/sync and /api/launcher/theme every 15 minutes",
                    value = config.syncEnabled,
                    onValueChanged = { viewModel.setSyncEnabled(it) },
                )
                Preference(
                    title = "Sync now",
                    icon = R.drawable.autorenew_24px,
                    summary = syncStatus,
                    enabled = !status.syncing,
                    onClick = { viewModel.syncNow() },
                )
            }
        }

        item {
            PreferenceCategory("Dynamic theme") {
                SwitchPreference(
                    title = "Apply B2M weekly colours",
                    summary = "Generates a native Kvaesitso colour scheme from the server palette",
                    value = config.applyTheme,
                    onValueChanged = { viewModel.setApplyTheme(it) },
                )
                SwitchPreference(
                    title = "Apply generated wallpaper",
                    summary = "Downloads the server SVG wallpaper and sets it natively",
                    value = config.applyWallpaper,
                    onValueChanged = { viewModel.setApplyWallpaper(it) },
                )
                val theme: B2mTheme? = sync?.theme
                Preference(
                    title = "Active theme",
                    summary = if (theme == null) {
                        "Waiting for the first sync"
                    } else {
                        "${theme.name} · week ${theme.weekStart.ifBlank { "?" }} · ${theme.source.ifBlank { "b2m" }}"
                    },
                    icon = {
                        if (theme == null) {
                            Box(Modifier.size(28.dp))
                        } else {
                            val preview = remember(theme) { theme.toPreview() }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color(preview.primary))
                                )
                                Box(
                                    Modifier
                                        .padding(start = 4.dp)
                                        .size(18.dp)
                                        .clip(CircleShape)
                                        .background(Color(preview.accent))
                                )
                            }
                        }
                    },
                )
                Preference(
                    title = "Open full B2M interface",
                    icon = R.drawable.open_in_browser_24px,
                    summary = "WebView with the saved PIN session",
                    enabled = config.configured,
                    onClick = { viewModel.openWeb(context) },
                )
            }
        }

        item {
            PreferenceCategory("Focus lock · KernelSU Next") {
                SwitchPreference(
                    title = "Freeze procrastination apps",
                    summary = "Uses su + cmd package suspend when the server says locked = true",
                    value = config.rootLockEnabled,
                    onValueChanged = {
                        viewModel.setRootLockEnabled(it)
                        viewModel.syncNow()
                    },
                )
                Preference(
                    title = "Blocked apps",
                    summary = buildString {
                        append("${config.blockedPackages.size} selected")
                        append(" · system apps, Settings, Phone, SMS, launcher and root managers are always protected")
                    },
                    icon = R.drawable.lock_24px,
                    onClick = { backStack.add(B2mBlockedAppsRoute) },
                )
                Preference(
                    title = "Focus lock status",
                    summary = lockStatus,
                    icon = if (config.emergencyActive) R.drawable.lock_open_20px else R.drawable.lock_24px,
                )
                Preference(
                    title = "Test root access",
                    summary = rootMessage ?: when (status.rootAvailable) {
                        true -> "Root access granted"
                        false -> "Root access denied"
                        null -> "Tap to run su -c id"
                    },
                    icon = R.drawable.verified_20px,
                    onClick = { viewModel.checkRoot() },
                )
                Preference(
                    title = if (config.emergencyActive) "Resume locking now" else "Emergency unlock",
                    summary = if (config.emergencyActive) {
                        "Locking is paused. Tap to enforce the server lock again."
                    } else {
                        "Unsuspends every frozen app offline for 4 hours. Works without a server."
                    },
                    icon = R.drawable.warning_24px,
                    onClick = {
                        if (config.emergencyActive) viewModel.resumeLocking()
                        else viewModel.emergencyUnlock()
                    },
                )
                status.lockMessage?.let { message ->
                    Preference(
                        title = "Blocker message",
                        summary = message,
                        icon = R.drawable.rule_settings_24px,
                    )
                }
            }
        }

        item {
            PreferenceCategory("Notifications") {
                SwitchPreference(
                    title = "B2M notifications",
                    summary = "Posts new mail, issues, servers and lock changes to the Android shade",
                    value = config.notificationsEnabled,
                    onValueChanged = { enabled ->
                        viewModel.setNotificationsEnabled(enabled)
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    },
                )
            }
        }

        item {
            PreferenceCategory("Updates") {
                SwitchPreference(
                    title = "Check GitHub releases daily",
                    summary = "Silently checks ${de.mm20.launcher2.b2m.B2mApi.RELEASES_URL} in the background",
                    value = config.autoUpdateCheck,
                    onValueChanged = { viewModel.setAutoUpdateCheck(it) },
                )
                SwitchPreference(
                    title = "Silent OTA via root",
                    summary = "Installs the downloaded APK with su -c \"pm install -r\". Falls back to the system installer.",
                    value = config.silentOta,
                    onValueChanged = { viewModel.setSilentOta(it) },
                )
                Preference(
                    title = if (updateBusy) "Checking for updates…" else "Check for updates",
                    summary = updateMessage ?: "Compares this build with the latest GitHub release",
                    icon = R.drawable.settings_backup_restore_24px,
                    onClick = { viewModel.checkUpdates(context) },
                )
                Preference(
                    title = "Open release page",
                    summary = "github.com/INiNiDS/Kvaesitso/releases",
                    icon = R.drawable.open_in_new_24px,
                    onClick = { viewModel.openReleasePage(context) },
                )
            }
        }

        if (status.error != null) {
            item {
                PreferenceCategory {
                    Preference(
                        title = "Sync problem",
                        summary = status.error,
                        icon = R.drawable.warning_24px,
                    )
                }
            }
        }

        item {
            PreferenceCategory {
                Preference(
                    title = "How B2M sync works",
                    summary = "The server snapshot is cached locally, so the home card keeps working when the network drops. " +
                        "The blocker only synchronises after a successful response; emergency unlock always works offline.",
                    icon = R.drawable.cloud_20px,
                )
            }
        }
    }
}

@Composable
fun B2mSettingsPreviewColors(theme: B2mTheme) {
    val preview = theme.toPreview()
    Row(modifier = Modifier.padding(4.dp)) {
        Box(
            modifier = Modifier
                .size(12.dp)
                .clip(CircleShape)
                .background(Color(preview.background))
        )
        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .size(12.dp)
                .clip(CircleShape)
                .background(Color(preview.primary))
        )
        Box(
            modifier = Modifier
                .padding(start = 4.dp)
                .size(12.dp)
                .clip(CircleShape)
                .background(Color(preview.accent))
        )
    }
    Text(text = preview.name, style = MaterialTheme.typography.bodySmall)
}
