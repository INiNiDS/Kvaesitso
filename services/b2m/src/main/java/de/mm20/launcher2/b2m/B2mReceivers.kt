package de.mm20.launcher2.b2m

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.context.GlobalContext

class B2mEmergencyUnlockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val repository = runCatching {
                    GlobalContext.getKoinApplicationOrNull()?.koin?.get<B2mRepository>()
                }.getOrNull()
                if (repository != null) {
                    repository.emergencyUnlock()
                } else {
                    val store = B2mConfigStore(context)
                    val root = B2mRoot(context, store)
                    root.emergencyUnlock()
                    B2mNotifier(context).notifyEmergencyUnlocked()
                }
            } catch (_: Exception) {
                // Best effort: the settings screen has a second emergency button.
            } finally {
                pending.finish()
            }
        }
    }
}

class B2mBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED &&
            intent?.action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }
        B2mScheduler.ensureScheduled(context)
        B2mScheduler.scheduleImmediate(context)
    }
}
