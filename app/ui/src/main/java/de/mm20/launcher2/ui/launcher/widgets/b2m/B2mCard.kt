package de.mm20.launcher2.ui.launcher.widgets.b2m

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import de.mm20.launcher2.b2m.B2mRepository
import de.mm20.launcher2.b2m.B2mSync
import de.mm20.launcher2.b2m.B2mWebActivity
import de.mm20.launcher2.ui.R
import org.koin.compose.koinInject
import android.text.format.DateFormat
import java.util.Date

/**
 * Pinned B2M summary card on the launcher home screen.
 */
@Composable
fun B2mCard(modifier: Modifier = Modifier) {
    val repository: B2mRepository = koinInject()
    val config by repository.config.collectAsState()
    val sync by repository.state.collectAsState()
    val status by repository.status.collectAsState()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        repository.refreshIfStale()
    }

    if (!config.configured) return

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "B2M",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = buildString {
                            append(sync?.date?.ifBlank { null } ?: "Daily command centre")
                            sync?.day?.topic?.let { topic -> append(" · $topic") }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val locked = sync?.locked == true
                Surface(
                    color = if (config.emergencyActive) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else if (locked) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    shape = RoundedCornerShape(50),
                ) {
                    Text(
                        text = when {
                            config.emergencyActive -> "EMERGENCY"
                            locked -> "LOCKED"
                            else -> "OPEN"
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (config.emergencyActive) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else if (locked) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        },
                    )
                }
                IconButton(onClick = { repository.requestRefresh() }) {
                    Icon(
                        painter = painterResource(R.drawable.autorenew_24px),
                        contentDescription = "Sync B2M",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            val snapshot = sync
            if (snapshot == null) {
                Text(
                    text = status.error ?: "Waiting for the first B2M sync…",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (status.error != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            } else {
                SyncSummary(snapshot)
            }

            status.error?.let { error ->
                if (snapshot != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(6.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = { B2mWebActivity.open(context, config, "/learn") },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.open_in_browser_24px),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text("Open B2M")
                }
                if (snapshot?.locked == true || config.emergencyActive) {
                    TextButton(
                        onClick = {
                            if (config.emergencyActive) repository.resumeLocking()
                            else repository.emergencyUnlock()
                        },
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.warning_24px),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.size(6.dp))
                        Text(if (config.emergencyActive) "Resume lock" else "Unlock")
                    }
                } else {
                    Text(
                        text = status.lastSyncAt.takeIf { it > 0 }?.let {
                            DateFormat.getTimeFormat(context).format(Date(it))
                        } ?: "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SyncSummary(sync: B2mSync) {
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Stat("IELTS", "${sync.lock.ielts.percent}%")
            Stat("TRAINING", if (sync.training.done) "Done" else "Pending")
            Stat("MAIL", "${sync.mail.unread}")
            Stat("ISSUES", "${sync.issueSummary.open}")
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { (sync.lock.ielts.percent / 100f).coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp),
        )
        Spacer(Modifier.height(8.dp))

        val nextEvent = sync.calendar.firstOrNull()
        if (nextEvent != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.calendar_today_24px),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = "${nextEvent.day} ${nextEvent.startTime ?: "all day"} · ${nextEvent.title}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        val latestMail = sync.mail.messages.firstOrNull()
        if (latestMail != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.mail_24px),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = "${sync.mail.unread} unread · ${latestMail.subject}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        val project = sync.projects.firstOrNull()
        val issue = sync.issues.firstOrNull()
        if (project != null || issue != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    painter = painterResource(R.drawable.bug_report_24px),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.secondary,
                )
                Spacer(Modifier.size(6.dp))
                Text(
                    text = buildString {
                        if (project != null) {
                            append("${project.name}: ${project.status}")
                        }
                        if (issue != null) {
                            if (isNotEmpty()) append(" · ")
                            append("Issue: ${issue.title}")
                        }
                    },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(4.dp))
        }

        if (sync.locked && sync.lock.reasons.isNotEmpty()) {
            Text(
                text = sync.lock.reasons.first(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
