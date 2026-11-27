package com.studybuddy.app.school

import com.google.firebase.firestore.FieldValue
import com.studybuddy.app.notifications.Announcement
import com.studybuddy.app.notifications.userDocument
import java.util.UUID

private val courseworkIdPattern = Regex("[A-Za-z0-9_-]{1,128}")

internal data class CourseworkLink(val teacherUid: String, val id: String) {
    val reminderId: String get() = "coursework_${UUID.nameUUIDFromBytes("$teacherUid/$id".toByteArray(Charsets.UTF_8))}"
    val valid: Boolean get() = courseworkIdPattern.matches(teacherUid) && courseworkIdPattern.matches(id)
}

internal fun Announcement.courseworkLink(): CourseworkLink? {
    if (linkKind != "coursework") return null
    return CourseworkLink(teacherUid ?: return null, linkId ?: return null).takeIf { it.valid }
}

internal fun courseworkProgress(uid: String, teacherUid: String) =
    userDocument(uid).collection("courseworkProgress").document(teacherUid).collection("items")

internal fun setCourseworkDone(uid: String, link: CourseworkLink, done: Boolean) =
    courseworkProgress(uid, link.teacherUid).document(link.id).set(mapOf(
        "done" to done,
        "updatedAt" to FieldValue.serverTimestamp(),
    ))
