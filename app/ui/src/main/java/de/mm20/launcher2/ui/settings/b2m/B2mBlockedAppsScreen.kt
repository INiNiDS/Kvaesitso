package de.mm20.launcher2.ui.settings.b2m

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import de.mm20.launcher2.b2m.B2mConfigStore
import de.mm20.launcher2.b2m.B2mRepository
import de.mm20.launcher2.b2m.B2mRoot
import de.mm20.launcher2.ui.R
import de.mm20.launcher2.ui.component.preferences.Preference
import de.mm20.launcher2.ui.component.preferences.PreferenceCategory
import de.mm20.launcher2.ui.component.preferences.PreferenceScreen
import org.koin.compose.koinInject

private data class BlockableApp(
    val label: String,
    val packageName: String,
)

@Composable
fun B2mBlockedAppsScreen() {
    val context = LocalContext.current
    val configStore: B2mConfigStore = koinInject()
    val root: B2mRoot = koinInject()
    val repository: B2mRepository = koinInject()
    val config by configStore.config.collectAsState()

    var query by remember { mutableStateOf("") }

    val apps = remember(context) {
        val pm = context.packageManager
        pm.getInstalledApplications(0)
            .asSequence()
            .filter { app ->
                pm.getLaunchIntentForPackage(app.packageName) != null &&
                    !root.isProtected(app.packageName)
            }
            .map { app ->
                BlockableApp(
                    label = app.loadLabel(pm).toString(),
                    packageName = app.packageName,
                )
            }
            .sortedBy { it.label.lowercase() }
            .toList()
    }

    val filtered = remember(apps, query) {
        if (query.isBlank()) apps
        else apps.filter {
            it.label.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    fun toggle(packageName: String) {
        val current = configStore.current().blockedPackages
        val updated = if (packageName in current) current - packageName else current + packageName
        configStore.setBlockedPackages(updated)
        repository.requestLockReconcile()
    }

    PreferenceScreen(title = "Blocked apps") {
        item {
            PreferenceCategory {
                Preference(
                    title = "Protected apps",
                    summary = "System apps, Settings, Phone, SMS, this launcher and KernelSU Next / Magisk managers cannot be blocked. " +
                        "The list below only contains user apps with a launcher icon.",
                    icon = R.drawable.lock_24px,
                )
            }
        }
        item {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("Search apps") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
        }
        item {
            PreferenceCategory("${config.blockedPackages.size} selected") { }
        }
        items(filtered, key = { it.packageName }) { app ->
            val selected = app.packageName in config.blockedPackages
            Preference(
                title = { Text(app.label) },
                summary = { Text(app.packageName) },
                icon = { AppIcon(app.packageName) },
                onClick = { toggle(app.packageName) },
                controls = {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { toggle(app.packageName) },
                    )
                },
            )
        }
        if (filtered.isEmpty()) {
            item {
                Preference(
                    title = "No matching apps",
                    summary = "Every installed user app is either already protected or filtered by the search.",
                    icon = R.drawable.warning_24px,
                )
            }
        }
    }
}

@Composable
private fun AppIcon(packageName: String) {
    val context = LocalContext.current
    val bitmap = remember(packageName) {
        runCatching {
            context.packageManager.getApplicationIcon(packageName).toBitmap(64, 64)
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
        )
    } else {
        Icon(
            painter = painterResource(R.drawable.android_24px),
            contentDescription = null,
            modifier = Modifier.size(28.dp),
        )
    }
}
