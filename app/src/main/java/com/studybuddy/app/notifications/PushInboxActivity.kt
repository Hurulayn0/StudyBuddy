package com.studybuddy.app.notifications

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
import androidx.compose.ui.unit.dp
import com.google.firebase.auth.FirebaseAuth
import com.studybuddy.app.AccountRole
import com.studybuddy.app.rememberAccountSession
import com.studybuddy.app.ui.theme.StudyBuddyTheme

class PushInboxActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uid = intent.getStringExtra("uid")
        val id = intent.getStringExtra("announcement_id")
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
                            val (items, error) = rememberAnnouncements(uid)
                            val selected = items.firstOrNull { it.id == id }
                            var reminder by rememberSaveable { mutableStateOf(false) }
                            if (selected != null) {
                                LinkedRecord(selected)
                                AnnouncementCard(selected) {
                                    TextButton(onClick = { reminder = true }) { Text("Schedule reminder") }
                                }
                                if (reminder) AnnouncementReminderDialog(uid, items, selected.id) { reminder = false }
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
}

@Composable
internal fun LinkedRecord(announcement: Announcement) {
    if (announcement.linkKind == null && announcement.linkId == null) return
    val teacher = announcement.teacherUid.orEmpty()
    val id = announcement.linkId.orEmpty()
    val collection = when (announcement.linkKind) {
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
