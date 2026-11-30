package com.studybuddy.app.notifications

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.MetadataChanges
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
    val imageJpeg: String? = null,
    val threadId: String? = null,
    val teacherName: String? = null,
)

internal data class AnnouncementFeed(val items: List<Announcement>, val error: String?, val loading: Boolean)

internal fun userDocument(uid: String) = FirebaseConnection.firestore().collection("users").document(uid)

internal fun scheduledAnnouncementTime(day: LocalDate, time: LocalTime, zone: ZoneId): Date =
    Date.from(day.atTime(time).atZone(zone).toInstant())

internal fun List<Announcement>.linkedCourseworkDeliveries(courseworkId: String): List<Announcement> =
    filter { it.linkKind == "coursework" && it.linkId == courseworkId }

internal fun announcementFields(
    title: String, body: String, type: String, recipients: List<String>,
    linkKind: String?, linkId: String?, lessonId: String?, due: Date?,
    sendNow: Boolean, scheduledFor: Date? = null, imageJpeg: String? = null,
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
    imageJpeg?.let { put("imageJpeg", it) }
}

@Composable
internal fun rememberAnnouncements(
    uid: String,
    teacher: Boolean = false,
    notifyOnNew: Boolean = false,
): AnnouncementFeed {
    val context = LocalContext.current.applicationContext
    var items by remember(uid, teacher) { mutableStateOf(emptyList<Announcement>()) }
    var error by remember(uid, teacher) { mutableStateOf<String?>(null) }
    var loaded by remember(uid, teacher) { mutableStateOf(false) }
    DisposableEffect(uid, teacher, notifyOnNew, context) {
        var previousServerIds: Set<String>? = null
        val listener = userDocument(uid).collection(if (teacher) "announcements" else "inbox")
            .orderBy(if (teacher) "createdAt" else "sentAt", Query.Direction.DESCENDING)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
                if (snapshot != null) items = snapshot.documents.mapNotNull { it.toAnnouncement() }
                error = if (failure != null) "Couldn't load announcements." else null
                if (snapshot?.metadata?.isFromCache == false) loaded = true
                if (notifyOnNew && !teacher && snapshot?.metadata?.isFromCache == false) {
                    val current = items.map { it.id }.toSet()
                    val previous = previousServerIds
                    previousServerIds = current
                    if (previous != null) items.filter { it.id !in previous }.forEach { item ->
                        AnnouncementNotifications.receive(context, uid, item.id, item.threadId != null)
                    }
                }
            }
        onDispose { listener.remove() }
    }
    return AnnouncementFeed(items, error, !loaded && error == null)
}

internal fun DocumentSnapshot.toAnnouncement(): Announcement? {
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
        imageJpeg = getString("imageJpeg"),
        threadId = getString("threadId"),
        teacherName = getString("teacherName"),
    )
}
