package com.studybuddy.app.notifications

import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.DocumentSnapshot

private val threadIdPattern = Regex("[A-Za-z0-9_-]{1,128}")

internal fun Announcement.originalAnnouncementId(): String? {
    val teacher = teacherUid ?: return null
    val original = threadId ?: id.removePrefix("${teacher}_").takeIf { it != id }
    return original?.takeIf(threadIdPattern::matches)
}

internal fun queueTeacherFollowUp(
    teacher: String, id: String, replyId: String, student: String, thread: String, title: String, body: String,
): Task<Boolean> {
    if (FirebaseConnection.auth().currentUser?.uid != teacher) {
        return Tasks.forException(FirebaseAuthRequired())
    }
    val ref = userDocument(teacher).collection("announcements").document(id)
    val fields = announcementFields(title, body, "general", listOf(student), null, null, null, null, true)
    return ref.firestore.runTransaction { transaction ->
        val previous = transaction.get(ref)
        if (previous.exists()) {
            return@runTransaction previous.getString("replyTo") == replyId &&
                previous.getString("threadId") == thread && previous.get("targets") == listOf(student) &&
                previous.getString("body") == body
        }
        transaction.set(ref, fields + mapOf("replyTo" to replyId, "threadId" to thread))
        true
    }
}

internal class FirebaseAuthRequired : IllegalStateException("The signed-in account changed.")

internal data class ConversationMessage(val id: String, val body: String, val time: Long, val fromTeacher: Boolean)

internal data class AnnouncementConversation(
    val teacher: String,
    val student: String,
    val messages: List<ConversationMessage>,
)

internal fun ownAnnouncementReplies(uid: String, teacher: String, thread: String): Query =
    userDocument(teacher).collection("announcementReplies")
        .whereEqualTo("studentUid", uid).whereEqualTo("announcementId", thread)

internal fun conversationHistory(
    item: Announcement,
    inbox: List<Announcement>,
    replies: List<DocumentSnapshot>,
    studentName: String,
): AnnouncementConversation {
    val thread = item.originalAnnouncementId()
    val root = "${item.teacherUid}_$thread"
    val notices = (listOf(item) + inbox).filter {
        it.teacherUid == item.teacherUid && (it.id == root || it.threadId == thread)
    }.distinctBy { it.id }
    val teacherName = notices.firstNotNullOfOrNull { it.teacherName?.takeIf(String::isNotBlank) } ?: "Teacher"
    val messages = buildList {
        notices.forEach { notice ->
            notice.submittedAt?.let { add(ConversationMessage(notice.id, notice.body, it.time, true)) }
        }
        replies.distinctBy { it.id }.forEach { reply ->
            val body = reply.getString("body") ?: return@forEach
            val time = reply.getDate("createdAt") ?: return@forEach
            add(ConversationMessage(reply.id, body, time.time, false))
        }
    }.sortedWith(compareBy(ConversationMessage::time, ConversationMessage::id))
    return AnnouncementConversation(teacherName, studentName, messages)
}

internal fun loadAnnouncementConversation(uid: String, item: Announcement): Task<AnnouncementConversation> {
    val teacher = item.teacherUid?.takeIf(threadIdPattern::matches)
    val thread = item.originalAnnouncementId()
    val user = FirebaseConnection.auth().currentUser
    if (teacher == null || thread == null || user?.uid != uid) {
        return Tasks.forException(IllegalArgumentException("Conversation is unavailable"))
    }
    val profile = userDocument(uid)
    val inbox = profile.collection("inbox")
    val original = inbox.document("${teacher}_$thread").get(Source.SERVER)
    val student = profile.get(Source.SERVER)
    val replies = ownAnnouncementReplies(uid, teacher, thread)
        .orderBy("createdAt", Query.Direction.DESCENDING).limit(12).get(Source.SERVER)
    val followUps = inbox.whereEqualTo("teacherUid", teacher).whereEqualTo("threadId", thread)
        .orderBy("sentAt", Query.Direction.DESCENDING).limit(12).get(Source.SERVER)
    return Tasks.whenAll(original, student, replies, followUps).onSuccessTask {
        if (FirebaseConnection.auth().currentUser?.uid != uid) {
            return@onSuccessTask Tasks.forException(IllegalStateException("Account changed"))
        }
        val studentName = user.displayName?.takeIf(String::isNotBlank)
            ?: student.result.getString("displayName")?.takeIf(String::isNotBlank)
            ?: student.result.getString("name")?.takeIf(String::isNotBlank)
            ?: user.email?.substringBefore('@') ?: "Student"
        val sent = listOfNotNull(original.result.toAnnouncement()) +
            followUps.result.documents.mapNotNull { it.toAnnouncement() }
        Tasks.forResult(conversationHistory(item, sent, replies.result.documents, studentName))
    }
}
