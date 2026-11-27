package com.studybuddy.app.notifications

import androidx.compose.runtime.*
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Query
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.Date

internal enum class AnnouncementType(val wireValue: String, val label: String) {
    GENERAL("general", "General announcement"),
    ASSIGNMENT("assignment", "Assignment"),
    EXAM("exam", "Exam");

    companion object {
        fun fromFirestore(value: String?) = entries.firstOrNull { it.wireValue == value } ?: GENERAL
    }
}

internal data class Announcement(
    val id: String,
    val title: String,
    val body: String,
    val status: String,
    val read: Boolean,
    val retryable: Boolean,
    val type: AnnouncementType,
    val submittedAt: Date?,
    val completedAt: Date?,
    val pushSentAt: Date?,
    val recipientCount: Long,
    val recipientsWithPush: Long?,
    val pushAccepted: Long,
    val pushUnconfirmed: Long,
    val createdAt: Date?,
    val recipients: List<String>?,
    val intendedRecipientCount: Long?,
    val teacherUid: String? = null,
    val linkKind: String? = null,
    val linkId: String? = null,
    val lessonId: String? = null,
    val due: Date? = null,
    val scheduledFor: Date? = null,
)

internal fun userDocument(uid: String) = FirebaseConnection.firestore().collection("users").document(uid)

internal fun scheduledAnnouncementTime(day: LocalDate, time: LocalTime, zone: ZoneId): Date =
    Date.from(day.atTime(time).atZone(zone).toInstant())

internal fun Announcement.canHideFromTeacherHistory(): Boolean = status == "delivered" && pushAccepted > 0

internal fun announcementFields(
    title: String, body: String, type: String, recipients: List<String>,
    linkKind: String?, linkId: String?, lessonId: String?, due: Date?,
    sendNow: Boolean, scheduledFor: Date? = null,
): Map<String, Any> = buildMap {
    put("title", title.trim())
    put("body", body.trim())
    put("type", type)
    put("targets", recipients.distinct())
    put("createdAt", com.google.firebase.firestore.FieldValue.serverTimestamp())
    put("status", if (scheduledFor != null) "scheduled" else if (sendNow) "queued" else "draft")
    if (sendNow && scheduledFor == null) put("sentAt", com.google.firebase.firestore.FieldValue.serverTimestamp())
    scheduledFor?.let { put("scheduledFor", it) }
    linkKind?.let { put("linkKind", it) }
    linkId?.let { put("linkId", it) }
    lessonId?.let { put("lessonId", it) }
    due?.let { put("due", it) }
}

@Composable
internal fun rememberAnnouncements(uid: String, teacher: Boolean = false): Pair<List<Announcement>, String?> {
    var items by remember(uid, teacher) { mutableStateOf(emptyList<Announcement>()) }
    var error by remember(uid, teacher) { mutableStateOf<String?>(null) }
    DisposableEffect(uid, teacher) {
        val listener = userDocument(uid).collection(if (teacher) "announcements" else "inbox")
            .orderBy(if (teacher) "createdAt" else "sentAt", Query.Direction.DESCENDING)
            .addSnapshotListener { snapshot, failure ->
                items = snapshot?.documents.orEmpty()
                    .filterNot { teacher && it.getBoolean("hiddenFromTeacherHistory") == true }
                    .mapNotNull { it.toAnnouncement() }
                error = if (failure != null) "Couldn't load announcements." else null
            }
        onDispose { listener.remove() }
    }
    return items to error
}

private fun DocumentSnapshot.toAnnouncement(): Announcement? {
    return Announcement(
        id = id,
        title = getString("title") ?: return null,
        body = getString("body") ?: return null,
        status = getString("status").orEmpty(),
        read = getBoolean("read") ?: false,
        retryable = getBoolean("retryable") ?: false,
        type = AnnouncementType.fromFirestore(getString("type")),
        submittedAt = getDate("sentAt"),
        completedAt = getDate("completedAt"),
        pushSentAt = getDate("pushSentAt"),
        recipientCount = getLong("recipientCount") ?: 0,
        recipientsWithPush = getLong("recipientsWithPush"),
        pushAccepted = getLong("pushAccepted") ?: 0,
        pushUnconfirmed = getLong("pushUnconfirmed") ?: 0,
        createdAt = getDate("createdAt"),
        recipients = ((get("recipientIds") ?: get("targets")) as? List<*>)?.filterIsInstance<String>(),
        intendedRecipientCount = getLong("intendedRecipientCount"),
        teacherUid = getString("teacherUid"),
        linkKind = getString("linkKind"),
        linkId = getString("linkId"),
        lessonId = getString("lessonId"),
        due = getDate("due"),
        scheduledFor = getDate("scheduledFor"),
    )
}
