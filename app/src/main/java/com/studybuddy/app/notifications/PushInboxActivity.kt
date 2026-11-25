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
                val auth = remember { if (FirebaseConnection.initialize(this)) FirebaseAuth.getInstance() else null }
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
