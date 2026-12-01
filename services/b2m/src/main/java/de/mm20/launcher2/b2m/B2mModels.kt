package de.mm20.launcher2.b2m

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Lenient JSON shared by every B2M endpoint. The server keeps evolving, so
 * unknown properties must never break the launcher.
 */
val B2mJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    coerceInputValues = true
}

@Serializable
data class B2mSync(
    val schema: Int = 1,
    val generatedAt: String = "",
    val date: String = "",
    val timezone: String = "",
    val locked: Boolean = false,
    val lock: B2mLockInfo = B2mLockInfo(),
    val day: B2mDay = B2mDay(),
    val training: B2mTraining = B2mTraining(),
    val tasks: List<B2mTask> = emptyList(),
    val calendar: List<B2mCalendarEvent> = emptyList(),
    val issues: List<B2mIssue> = emptyList(),
    val issueSummary: B2mIssueSummary = B2mIssueSummary(),
    val mail: B2mMail = B2mMail(),
    val notifications: B2mNotifications = B2mNotifications(),
    val projects: List<B2mProject> = emptyList(),
    val theme: B2mTheme? = null,
)

@Serializable
data class B2mLockInfo(
    val ieltsDone: Boolean = false,
    val trainingDone: Boolean = false,
    val ielts: B2mIeltsProgress = B2mIeltsProgress(),
    val reasons: List<String> = emptyList(),
)

@Serializable
data class B2mIeltsProgress(
    val done: Int = 0,
    val total: Int = 0,
    val percent: Int = 0,
)

@Serializable
data class B2mDay(
    val topic: String? = null,
    val level: String? = null,
    val planTitle: String? = null,
    val items: List<B2mDayItem> = emptyList(),
)

@Serializable
data class B2mDayItem(
    val key: String = "",
    val label: String = "",
    val done: Boolean = false,
    val detail: String = "",
)

@Serializable
data class B2mTraining(
    val done: Boolean = false,
    val focus: String = "",
    val title: String = "",
    val minutes: Int = 0,
    val level: String? = null,
    val completedAt: String? = null,
    val note: String? = null,
    val exerciseCount: Int = 0,
)

@Serializable
data class B2mTask(
    val id: String = "",
    val title: String = "",
    val kind: String = "",
    val status: String = "",
    val done: Boolean = false,
    val due: String? = null,
    val href: String? = null,
)

@Serializable
data class B2mCalendarEvent(
    val id: Int = 0,
    val day: String = "",
    val startTime: String? = null,
    val endTime: String? = null,
    val allDay: Boolean = false,
    val title: String = "",
    val kind: String = "",
)

@Serializable
data class B2mIssue(
    val id: Int = 0,
    val title: String = "",
    val status: String = "",
    val priority: String = "",
    val project: String? = null,
    val dueDate: String? = null,
    val url: String? = null,
)

@Serializable
data class B2mIssueSummary(
    val open: Int = 0,
    val inProgress: Int = 0,
    val blocked: Int = 0,
    val done: Int = 0,
    val total: Int = 0,
    val overdue: Int = 0,
    val dueToday: Int = 0,
)

@Serializable
data class B2mMail(
    val unread: Int = 0,
    val important: Int = 0,
    val lastSync: String? = null,
    val lastError: String? = null,
    val messages: List<B2mMailMessage> = emptyList(),
)

@Serializable
data class B2mMailMessage(
    val id: Int = 0,
    val subject: String = "",
    val from: String? = null,
    val receivedAt: String = "",
    val important: Boolean = false,
    val snippet: String = "",
)

@Serializable
data class B2mNotifications(
    val unread: Int = 0,
    val events: List<B2mNotificationEvent> = emptyList(),
)

@Serializable
data class B2mNotificationEvent(
    val id: Int = 0,
    val kind: String = "",
    val title: String = "",
    val body: String = "",
    val source: String = "",
    val severity: String = "",
    val href: String? = null,
    val createdAt: String = "",
)

@Serializable
data class B2mProject(
    val key: String = "",
    val name: String = "",
    val kind: String = "",
    val status: String = "",
    val summary: String? = null,
    val url: String? = null,
    val openIssues: Int = 0,
    val checkedAt: String = "",
)

@Serializable
data class B2mTheme(
    val schema: Int = 1,
    val name: String = "B2M",
    val weekStart: String = "",
    val source: String = "",
    val colors: B2mThemeColors = B2mThemeColors(),
    val dark: Boolean = true,
    val pattern: String = "",
    val radius: String = "",
    val fontHeading: String = "",
    val fontBody: String = "",
    val wallpaperUrl: String = "",
    val wallpaperType: String = "svg",
    val generatedAt: String = "",
)

@Serializable
data class B2mThemeColors(
    val primary: String = "#7C9CFF",
    val background: String = "#0B0F1A",
    val surface: String = "#151B29",
    val accent: String = "#7CF6D0",
    val text: String = "#F4F7FF",
    val error: String = "#FF5F56",
    val muted: String = "#93A0B8",
    val border: String = "#24304A",
)

@Serializable
data class GithubRelease(
    @SerialName("tag_name") val tag: String = "",
    val name: String = "",
    @SerialName("html_url") val htmlUrl: String = "",
    val body: String = "",
    @SerialName("published_at") val publishedAt: String = "",
    @SerialName("prerelease") val prerelease: Boolean = false,
    @SerialName("draft") val draft: Boolean = false,
    val assets: List<GithubAsset> = emptyList(),
)

@Serializable
data class GithubAsset(
    val name: String = "",
    @SerialName("browser_download_url") val downloadUrl: String = "",
    val size: Long = 0,
)

/**
 * A sanitised snapshot body used for the home screen and the settings status.
 */
data class B2mThemePreview(
    val name: String,
    val primary: Int,
    val background: Int,
    val accent: Int,
    val text: Int,
)

fun B2mTheme.toPreview(): B2mThemePreview = B2mThemePreview(
    name = name.ifBlank { "B2M" },
    primary = parseHexColor(colors.primary, 0xFF7C9CFF.toInt()),
    background = parseHexColor(colors.background, 0xFF0B0F1A.toInt()),
    accent = parseHexColor(colors.accent, 0xFF7CF6D0.toInt()),
    text = parseHexColor(colors.text, 0xFFF4F7FF.toInt()),
)

fun parseHexColor(value: String?, fallback: Int): Int {
    if (value.isNullOrBlank()) return fallback
    return try {
        val cleaned = value.trim()
        when {
            cleaned.startsWith("#") && cleaned.length == 9 ->
                cleaned.substring(1).toLong(16).toInt()
            cleaned.startsWith("#") ->
                (0xFF000000L or cleaned.substring(1).toLong(16)).toInt()
            cleaned.startsWith("0x") ->
                cleaned.substring(2).toLong(16).toInt()
            else -> android.graphics.Color.parseColor(cleaned)
        }
    } catch (_: Exception) {
        fallback
    }
}
