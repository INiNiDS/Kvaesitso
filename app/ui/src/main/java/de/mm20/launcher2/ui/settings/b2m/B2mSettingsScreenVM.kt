package de.mm20.launcher2.ui.settings.b2m

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.mm20.launcher2.b2m.B2mConfigStore
import de.mm20.launcher2.b2m.B2mRepository
import de.mm20.launcher2.b2m.B2mScheduler
import de.mm20.launcher2.b2m.B2mWebActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

class B2mSettingsScreenVM : ViewModel(), KoinComponent {

    private val configStore: B2mConfigStore by inject()
    private val repository: B2mRepository by inject()

    val config = configStore.config
    val status = repository.status
    val sync = repository.state

    val updateMessage = MutableStateFlow<String?>(null)
    val updateBusy = MutableStateFlow(false)
    val rootMessage = MutableStateFlow<String?>(null)

    fun setServerUrl(url: String, context: Context) {
        configStore.setServerUrl(url)
        if (configStore.current().configured) {
            B2mScheduler.ensureScheduled(context)
        } else {
            B2mScheduler.cancel(context)
        }
    }

    fun setToken(token: String) = configStore.setToken(token)
    fun setPin(pin: String) = configStore.setPin(pin)
    fun setSyncEnabled(enabled: Boolean) = configStore.setSyncEnabled(enabled)
    fun setNotificationsEnabled(enabled: Boolean) = configStore.setNotificationsEnabled(enabled)
    fun setApplyTheme(enabled: Boolean) = configStore.setApplyTheme(enabled)
    fun setApplyWallpaper(enabled: Boolean) = configStore.setApplyWallpaper(enabled)
    fun setRootLockEnabled(enabled: Boolean) = configStore.setRootLockEnabled(enabled)
    fun setAutoUpdateCheck(enabled: Boolean) = configStore.setAutoUpdateCheck(enabled)
    fun setSilentOta(enabled: Boolean) = configStore.setSilentOta(enabled)

    fun syncNow() {
        viewModelScope.launch { repository.refresh() }
    }

    fun emergencyUnlock() = repository.emergencyUnlock()

    fun resumeLocking() = repository.resumeLocking()

    fun checkRoot() {
        viewModelScope.launch {
            val available = repository.testRoot()
            rootMessage.value = if (available) {
                "Root access granted (KernelSU Next / su)"
            } else {
                "Root access denied. Grant superuser access to the launcher."
            }
        }
    }

    fun checkUpdates(context: Context) {
        if (updateBusy.value) return
        viewModelScope.launch {
            updateBusy.value = true
            try {
                val silent = configStore.current().silentOta
                val result = repository.checkForUpdates(installSilently = silent)
                updateMessage.value = result.message
                if (result.available && !result.installed && !silent && !result.url.isNullOrBlank()) {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(result.url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            } finally {
                updateBusy.value = false
            }
        }
    }

    fun openWeb(context: Context) {
        B2mWebActivity.open(context, configStore.current(), "/learn")
    }

    fun openReleasePage(context: Context) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/INiNiDS/Kvaesitso/releases"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
