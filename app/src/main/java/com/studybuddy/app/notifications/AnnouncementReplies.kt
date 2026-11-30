package com.studybuddy.app.notifications

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.studybuddy.app.school.rememberTeacherStudents
import java.text.DateFormat
import java.util.Date
import java.util.UUID

@Composable
internal fun AnnouncementReplyButton(uid: String, announcement: Announcement) {
    var requestId by rememberSaveable(uid, announcement.id) { mutableStateOf<String?>(null) }
    var text by rememberSaveable(uid, announcement.id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by rememberSaveable(uid, announcement.id) { mutableStateOf(false) }
    TextButton(onClick = { requestId = UUID.randomUUID().toString(); text = ""; error = null; sent = false }) { Text("Reply to teacher") }
    if (sent) Text("Reply sent.")
    requestId?.let { id ->
        AlertDialog(
            onDismissRequest = { if (!sending) requestId = null },
            title = { Text("Reply to teacher") },
            text = {
                Column {
                    OutlinedTextField(text, { text = it.take(500) }, Modifier.fillMaxWidth(),
                        label = { Text("Message") }, enabled = !sending)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank() && !sending, onClick = {
                    sending = true
                    error = null
                    submitAnnouncementReply(uid, announcement, id, text.trim()).addOnCompleteListener { result ->
                        sending = false
                        if (result.isSuccessful && result.result == ReplySubmission.SAVED) {
                            requestId = null
                            sent = true
                        } else {
                            val code = (result.exception as? FirebaseFirestoreException)?.code
                            error = when (code) {
                                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                                    "Firestore denied this reply. Published rules must allow replies from this student’s inbox."
                                FirebaseFirestoreException.Code.UNAVAILABLE -> "Couldn't send the reply. Check your connection and try again."
                                else -> "Couldn't send this reply. Make sure the announcement is still available."
                            }
                        }
                    }
                }) { Text(if (sending) "Sending…" else "Send reply") }
            },
            dismissButton = { TextButton(enabled = !sending, onClick = { requestId = null }) { Text("Cancel") } },
        )
    }
}

private data class StudentReply(val id: String, val studentUid: String, val announcementId: String, val body: String, val createdAt: Date?)

@Composable
private fun TeacherFollowUpButton(uid: String, reply: StudentReply, title: String) {
    var id by rememberSaveable(reply.id) { mutableStateOf<String?>(null) }
    var body by rememberSaveable(reply.id) { mutableStateOf("") }
    var queued by rememberSaveable(reply.id) { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    TextButton(modifier = Modifier.testTag("follow-up-${reply.id}"), onClick = {
        id = userDocument(uid).collection("announcements").document().id
        body = ""
        queued = false
        error = null
    }) { Text("Reply to student") }
    if (queued) Text("Reply queued for delivery. Push delivery has not been confirmed.")
    id?.let { request ->
        AlertDialog(
            onDismissRequest = { if (!sending) id = null },
            title = { Text("Reply to student") },
            text = {
                Column {
                    OutlinedTextField(body, { body = it.take(500) }, Modifier.fillMaxWidth(),
                        label = { Text("Message") }, enabled = !sending)
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {
                TextButton(enabled = body.isNotBlank() && !sending, onClick = {
                    sending = true
                    error = null
                    queueTeacherFollowUp(uid, request, reply.id, reply.studentUid, reply.announcementId, title, body.trim())
                        .addOnCompleteListener { result ->
                            sending = false
                            if (result.isSuccessful && result.result) {
                                queued = true
                                id = null
                            } else {
                                val failure = result.exception
                                val code = (failure as? FirebaseFirestoreException)?.code
                                error = when {
                                    result.isSuccessful -> "This request already refers to another reply."
                                    failure is FirebaseAuthRequired || code == FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                                        "Sign in with the teacher account and try again."
                                    code == FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                                        "Firestore denied the reply. Check the published reply rules and the student's access to the original announcement."
                                    code == FirebaseFirestoreException.Code.UNAVAILABLE ||
                                        code == FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                                        "Couldn't reach Firestore. Check your connection and retry this reply."
                                    code == FirebaseFirestoreException.Code.FAILED_PRECONDITION ->
                                        "Firestore rejected a write requirement. Check the reply configuration."
                                    else -> "Couldn't queue this reply. Please try again."
                                }
                                android.util.Log.w("StudyBuddyReply", "Follow-up queue failed: ${code?.name ?: failure?.javaClass?.simpleName ?: "MISMATCH"}")
                            }
                        }
                }) { Text(if (sending) "Sending…" else "Send reply") }
            },
            dismissButton = { TextButton(enabled = !sending, onClick = { id = null }) { Text("Cancel") } },
        )
    }
}

@Composable
internal fun TeacherAnnouncementReplies(uid: String, announcements: List<Announcement>) {
    var replies by remember(uid) { mutableStateOf<List<StudentReply>>(emptyList()) }
    var failure by remember(uid) { mutableStateOf<FirebaseFirestoreException?>(null) }
    var serverSnapshot by remember(uid) { mutableStateOf(false) }
    var retry by remember(uid) { mutableIntStateOf(0) }
    var visibleCount by rememberSaveable(uid) { mutableLongStateOf(30L) }
    val (students) = rememberTeacherStudents(uid)
    val names = students.associate { it.id to (it.name.takeIf { name -> name.isNotBlank() && name != "Student" } ?: it.email.ifBlank { it.label }) }
    val titles = announcements.associate { it.id to it.title }
    DisposableEffect(uid, visibleCount, retry) {
        val registration = userDocument(uid).collection("announcementReplies")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(visibleCount)
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                failure = error
                if (error?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                    error?.code == FirebaseFirestoreException.Code.UNAUTHENTICATED) replies = emptyList()
                serverSnapshot = snapshot?.metadata?.isFromCache == false
                if (snapshot != null) replies = snapshot.documents.mapNotNull { doc ->
                    val studentUid = doc.getString("studentUid") ?: return@mapNotNull null
                    val announcementId = doc.getString("announcementId") ?: return@mapNotNull null
                    val body = doc.getString("body") ?: return@mapNotNull null
                    StudentReply(doc.id, studentUid, announcementId, body, doc.getDate("createdAt"))
                }
            }
        onDispose { registration.remove() }
    }
    Text("Student replies", style = MaterialTheme.typography.titleLarge)
    when {
        failure != null -> {
            val message = when (failure?.code) {
                FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                    "Firestore denied access. Published rules must allow this teacher to read their announcementReplies collection."
                FirebaseFirestoreException.Code.UNAUTHENTICATED -> "Sign in as a teacher to read replies."
                FirebaseFirestoreException.Code.FAILED_PRECONDITION -> "Firestore couldn't run the replies query. Check the createdAt index."
                else -> "Couldn't load replies. Check your connection and try again."
            }
            Text(message, color = MaterialTheme.colorScheme.error)
            TextButton(onClick = { failure = null; serverSnapshot = false; retry++ }) { Text("Retry replies") }
        }
        !serverSnapshot && replies.isEmpty() -> Text("Loading replies…")
        serverSnapshot && replies.isEmpty() -> Text("No student replies yet.")
    }
    val dateFormat = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        replies.forEach { reply -> key(reply.id) {
            Column {
                Text(titles[reply.announcementId] ?: "Original announcement unavailable", style = MaterialTheme.typography.titleMedium)
                Text(names[reply.studentUid] ?: "Student profile unavailable", style = MaterialTheme.typography.labelMedium)
                Text(reply.body)
                reply.createdAt?.let { Text(dateFormat.format(it), style = MaterialTheme.typography.bodySmall) }
                titles[reply.announcementId]?.let { TeacherFollowUpButton(uid, reply, it) }
            }
        } }
    }
    if (replies.size.toLong() == visibleCount) {
        TextButton(onClick = { visibleCount += 30L }) { Text("Show older replies") }
    }
}
