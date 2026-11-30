package com.studybuddy.app.notifications

import android.app.Notification
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.R
import com.studybuddy.app.school.courseworkLink
import java.text.DateFormat
import java.util.Date

private const val COURSEWORK_LAYOUT = "studybuddy.coursework_layout"

internal data class NotificationCoursework(
    val title: String,
    val type: AnnouncementType,
    val lesson: String?,
    val due: Date?,
    val body: String,
) {
    fun deadline(): String? = due?.let {
        val label = if (type == AnnouncementType.EXAM) "Exam date" else "Due"
        "$label · ${DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(it)}"
    }
}

internal fun loadNotificationCoursework(item: Announcement): Task<NotificationCoursework?> {
    val link = item.courseworkLink() ?: return Tasks.forResult(null)
    if (item.type == AnnouncementType.GENERAL || item.imageJpeg != null) return Tasks.forResult(null)
    val teacher = userDocument(link.teacherUid)
    return teacher.collection("coursework").document(link.id).get(Source.SERVER).onSuccessTask { record ->
        val title = record.getString("title")
        val type = AnnouncementType.fromFirestore(record.getString("type"))
        if (title.isNullOrBlank() || type != item.type) return@onSuccessTask Tasks.forResult(null)
        val work = NotificationCoursework(title, type, null, record.getDate("due"),
            record.getString("body")?.takeIf(String::isNotBlank) ?: item.body)
        val lessonId = record.getString("lessonId")?.takeIf { it.isNotBlank() && '/' !in it }
            ?: return@onSuccessTask Tasks.forResult(work)
        teacher.collection("lessons").document(lessonId).get(Source.SERVER).continueWith { lesson ->
            work.copy(lesson = if (lesson.isSuccessful) lesson.result.getString("name") else null)
        }
    }
}

private fun courseworkLayout(context: Context, fields: Bundle): RemoteViews =
    RemoteViews(context.packageName, R.layout.notification_coursework).apply {
        setTextViewText(R.id.coursework_notification_type, fields.getString("type"))
        setTextViewText(R.id.coursework_notification_title, fields.getString("title"))
        val details = fields.getString("details").orEmpty()
        setTextViewText(R.id.coursework_notification_details, details)
        setViewVisibility(R.id.coursework_notification_details, if (details.isBlank()) View.GONE else View.VISIBLE)
        setTextViewText(R.id.coursework_notification_body, fields.getString("body"))
    }

internal fun Notification.courseworkNotificationLayout(context: Context): RemoteViews? =
    extras.getBundle(COURSEWORK_LAYOUT)?.let { courseworkLayout(context, it) }

internal fun NotificationCompat.Builder.setCourseworkStyle(context: Context, work: NotificationCoursework) {
    val details = listOfNotNull(work.lesson, work.deadline()).joinToString(" · ")
    val fields = Bundle().apply {
        putString("type", work.type.label)
        putString("title", work.title)
        putString("details", details)
        putString("body", work.body)
    }
    addExtras(Bundle().apply { putBundle(COURSEWORK_LAYOUT, fields) })
    setContentTitle(work.title)
    setContentText("${work.type.label} · ${work.body}")
    setCustomBigContentView(courseworkLayout(context, fields))
    setStyle(NotificationCompat.DecoratedCustomViewStyle())
}
