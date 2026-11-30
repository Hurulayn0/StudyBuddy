package com.studybuddy.app.notifications

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.DocumentSnapshot
import com.studybuddy.app.AccountRole
import com.studybuddy.app.rememberAccountSession
import com.studybuddy.app.school.CourseworkLink
import com.studybuddy.app.school.courseworkLink
import com.studybuddy.app.ui.theme.StudyBuddyTheme

class PushInboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = intent.getStringExtra("uid")
        val id = intent.getStringExtra("announcement_id")
        val openReminder = intent.action == OPEN_REMINDER
        if (uid != null && intent.getBooleanExtra("system_notice", false)) StudentNotificationGroup.refresh(this, uid)
        val directTask = intent.getStringExtra("coursework_teacher")?.let { teacher ->
            intent.getStringExtra("coursework_id")?.let { CourseworkLink(teacher, it).takeIf { link -> link.valid } }
        }
        setContent {
            StudyBuddyTheme {
                val auth = remember { if (FirebaseConnection.initialize(this)) FirebaseConnection.auth() else null }
                val session = rememberAccountSession(auth)
                Surface {
                    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()
                        .verticalScroll(rememberScrollState()).padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { finish() }) { Text("‹ Back") }
                        if (uid != null && session.user?.uid == uid && session.role == AccountRole.STUDENT) {
                            if (directTask != null) {
                                LinkedRecord(directTask.teacherUid, "coursework", directTask.id)
                                return@Column
                            }
                            val (items, error) = rememberAnnouncements(uid)
                            val selected = items.firstOrNull { it.id == id }
                            var reminder by rememberSaveable(id) { mutableStateOf(openReminder) }
                            if (selected != null) {
                                LinkedRecord(selected)
                                val reminderId = selected.courseworkLink()?.reminderId ?: selected.id
                                val activeReminder = rememberActiveAnnouncementReminder(uid, selected.id, reminderId)
                                val hasConversation = selected.originalAnnouncementId() != null
                                AnnouncementCard(selected, showBody = !hasConversation) {
                                    selected.imageJpeg?.let { AnnouncementImage(it) }
                                    if (hasConversation) {
                                        val account = session.user
                                        val studentName = account?.displayName?.takeIf(String::isNotBlank)
                                            ?: account?.email?.substringBefore('@') ?: "Student"
                                        ConversationHistory(uid, selected, items, studentName)
                                    }
                                    if (selected.teacherUid != null) AnnouncementReplyButton(uid, selected)
                                    TextButton(onClick = { reminder = true }) {
                                        Text(if (activeReminder > 0) "Edit reminder" else "Remind me")
                                    }
                                }
                                if (reminder) {
                                    AnnouncementReminderDialog(uid, listOf(selected), selected.id) { reminder = false }
                                }
                            } else Text(error ?: "This announcement is loading or no longer available.")
                        } else {
                            Text(if (session.user?.uid == uid && session.role == null && session.message.isNotEmpty())
                                session.message else "Sign in with the student account that received this announcement.")
                        }
                    }
                }
            }
        }
    }

    internal companion object {
        private const val OPEN_REMINDER = "com.studybuddy.app.OPEN_ANNOUNCEMENT_REMINDER"

        fun openAnnouncement(context: Context, uid: String, id: String, remind: Boolean = false) =
            Intent(context, PushInboxActivity::class.java).apply { if (remind) action = OPEN_REMINDER }
            .putExtra("uid", uid).putExtra("announcement_id", id)
        fun openCoursework(context: Context, uid: String, link: CourseworkLink) = Intent(context, PushInboxActivity::class.java)
            .putExtra("uid", uid).putExtra("coursework_teacher", link.teacherUid).putExtra("coursework_id", link.id)
    }
}

@Composable
private fun ConversationHistory(uid: String, item: Announcement, inbox: List<Announcement>, studentName: String) {
    val teacher = item.teacherUid ?: return
    val thread = item.originalAnnouncementId() ?: return
    var replies by remember(uid, teacher, thread) { mutableStateOf<List<DocumentSnapshot>?>(null) }
    var failed by remember(uid, teacher, thread) { mutableStateOf(false) }
    DisposableEffect(uid, teacher, thread) {
        val listener = ownAnnouncementReplies(uid, teacher, thread).addSnapshotListener { snapshot, error ->
            failed = error != null
            if (snapshot != null) replies = snapshot.documents
        }
        onDispose { listener.remove() }
    }
    val conversation = conversationHistory(item, inbox, replies.orEmpty(), studentName)
    val format = remember { java.text.DateFormat.getDateTimeInstance() }
    Text("Conversation", style = MaterialTheme.typography.titleMedium)
    if (failed) Text("Couldn't load your replies.")
    else if (replies == null) Text("Loading replies…")
    conversation.messages.forEach { message ->
        key(message.fromTeacher, message.id) {
            val scheme = MaterialTheme.colorScheme
            Column(Modifier.fillMaxWidth()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(0.88f)
                        .align(if (message.fromTeacher) Alignment.Start else Alignment.End),
                    shape = MaterialTheme.shapes.medium,
                    color = if (message.fromTeacher) scheme.surface else scheme.primaryContainer,
                    contentColor = if (message.fromTeacher) scheme.onSurface else scheme.onPrimaryContainer,
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (message.fromTeacher) conversation.teacher else "${conversation.student} (you)",
                            style = MaterialTheme.typography.labelMedium)
                        Text(message.body)
                        Text(format.format(java.util.Date(message.time)), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
internal fun LinkedRecord(announcement: Announcement) {
    LinkedRecord(announcement.teacherUid.orEmpty(), announcement.linkKind, announcement.linkId.orEmpty())
}

@Composable
private fun LinkedRecord(teacher: String, kind: String?, id: String) {
    if (kind == null && id.isEmpty()) return
    val collection = when (kind) {
        "lesson" -> "lessons"
        "coursework" -> "coursework"
        else -> null
    }
    if (collection == null || teacher.isBlank() || '/' in teacher || id.isBlank() || '/' in id) {
        Text("This linked record is no longer available.")
        return
    }
    val ref = remember(teacher, collection, id) { userDocument(teacher).collection(collection).document(id) }
    var record by remember(ref) { mutableStateOf<com.google.firebase.firestore.DocumentSnapshot?>(null) }
    var unavailable by remember(ref) { mutableStateOf(false) }
    DisposableEffect(ref) {
        val listener = ref.addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { snapshot, error ->
            if (snapshot?.metadata?.isFromCache == true && error == null) return@addSnapshotListener
            record = snapshot?.takeIf { it.exists() }
            unavailable = record == null
        }
        onDispose { listener.remove() }
    }
    val item = record
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                unavailable -> Text("This linked record is no longer available.")
                item == null -> Text("Loading linked record…")
                collection == "lessons" -> {
                    Text(item.getString("name").orEmpty(), style = MaterialTheme.typography.headlineSmall)
                    Text(listOfNotNull(item.getString("teacher"), item.getString("room")).joinToString(" · "))
                    val start = item.getLong("start")
                    val end = item.getLong("end")
                    if (start != null && end != null) Text(
                        "${com.studybuddy.app.school.SchoolSchedule.time(start)} – ${com.studybuddy.app.school.SchoolSchedule.time(end)}")
                }
                else -> {
                    Text(AnnouncementType.fromFirestore(item.getString("type")).label)
                    Text(item.getString("title").orEmpty(), style = MaterialTheme.typography.headlineSmall)
                    Text(item.getString("body").orEmpty())
                    item.getDate("due")?.let { Text(java.text.DateFormat.getDateTimeInstance().format(it)) }
                }
            }
        }
    }
}
