package com.studybuddy.app.notifications

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.FieldValue
import java.util.Date

internal class AnnouncementValidationException(message: String) : IllegalArgumentException(message)

/** One stable form ID makes retrying an ambiguous save idempotent. Coursework and notice commit together. */
internal fun saveAnnouncementSubmission(
    uid: String, id: String, title: String, body: String, type: String, recipients: List<String>,
    linkKind: String?, linkId: String?, newDue: Date, sendNow: Boolean, scheduledFor: Date?, imageJpeg: String?,
): Task<Void> {
    val teacher = userDocument(uid)
    val notice = teacher.collection("announcements").document(id)
    return teacher.firestore.runTransaction<Void> { tx ->
        val existing = tx.get(notice)
        if (existing.exists()) {
            val createsWork = type in listOf("assignment", "exam") && linkKind != "coursework"
            val expectedKind = if (createsWork) "coursework" else linkKind
            val expectedLink = if (createsWork) id else linkId
            val expectedLesson = if (linkKind == "lesson") linkId else null
            if (existing.getString("title") != title.trim() || existing.getString("body") != body.trim() ||
                existing.getString("type") != type || existing.get("targets") != recipients.distinct() ||
                existing.getString("imageJpeg") != imageJpeg ||
                existing.getString("linkKind") != expectedKind || existing.getString("linkId") != expectedLink ||
                existing.getDate("scheduledFor") != scheduledFor ||
                (createsWork && (existing.getDate("due") != newDue || existing.getString("lessonId") != expectedLesson)) ||
                (existing.getString("status") == "draft") != (!sendNow && scheduledFor == null)) {
                throw AnnouncementValidationException("This submission was already saved. Open it in notification history before making another announcement.")
            }
            return@runTransaction null
        }
        if (recipients.isEmpty()) throw AnnouncementValidationException("Select at least one student.")
        if (imageJpeg != null) {
            val decoded = decodeAnnouncementImage(imageJpeg)
                ?: throw AnnouncementValidationException("The attached image is not a valid normalized JPEG within 36 KiB. Replace it or remove it explicitly.")
            decoded.recycle()
        }
        var kind = linkKind
        var recordId = linkId
        var lesson: String? = null
        var due: Date? = null
        var coursework: Map<String, Any>? = null
        if (kind == "coursework" && recordId != null) {
            val work = tx.get(teacher.collection("coursework").document(recordId))
            if (!work.exists()) throw AnnouncementValidationException("The selected assignment or exam was removed. Select another record.")
            val assigned = work.get("students") as? List<*> ?: emptyList<Any>()
            if (!assigned.containsAll(recipients)) throw AnnouncementValidationException("Some selected students are not assigned to this coursework.")
            if (type != "general" && work.getString("type") != type) throw AnnouncementValidationException("Select coursework of the same Assignment or Exam type.")
            lesson = work.getString("lessonId")
            due = work.getDate("due") ?: throw AnnouncementValidationException("The selected coursework has no valid due date.")
        } else if (type in listOf("assignment", "exam")) {
            lesson = if (kind == "lesson") recordId else null
            if (newDue <= Date()) throw AnnouncementValidationException("Choose a future due date.")
            due = newDue
            kind = "coursework"
            recordId = id
            coursework = buildMap {
                put("title", title.trim()); put("body", body.trim()); put("type", type)
                put("students", recipients.distinct()); put("due", newDue)
                put("createdAt", FieldValue.serverTimestamp()); put("completionStatus", "assigned")
                if (lesson != null) put("lessonId", lesson) else put("standalone", true)
            }
        } else if (kind == "lesson") lesson = recordId
        if (lesson != null) {
            val course = tx.get(teacher.collection("lessons").document(lesson))
            if (!course.exists() || (course.get("students") as? List<*>)?.containsAll(recipients) != true) {
                throw AnnouncementValidationException("Some selected students are no longer assigned to this lesson.")
            }
        }
        if (scheduledFor != null && (scheduledFor <= Date() || (due != null && scheduledFor >= due))) {
            throw AnnouncementValidationException("Schedule the notification in the future and before the due date.")
        }
        if (coursework != null) tx.set(teacher.collection("coursework").document(id), coursework)
        tx.set(notice, announcementFields(title, body, type, recipients, kind, recordId, lesson, due,
            sendNow, scheduledFor, imageJpeg))
        null
    }.addOnSuccessListener {
        if (sendNow && scheduledFor == null) requestInstantAnnouncement(uid, id)
    }
}
