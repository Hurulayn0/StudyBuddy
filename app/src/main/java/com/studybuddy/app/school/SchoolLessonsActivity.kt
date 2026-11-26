package com.studybuddy.app.school

import com.studybuddy.app.notifications.FirebaseConnection

import android.Manifest
import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.studybuddy.app.AccountRole
import com.studybuddy.app.rememberAccountSession
import com.studybuddy.app.ui.theme.StudyBuddyTheme
import java.util.Calendar
import kotlinx.coroutines.delay

class SchoolLessonsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SchoolSchedule.reconcile(this)
        val requestsTeacherMode = intent.getBooleanExtra("teacher_mode", false)
        setContent {
            StudyBuddyTheme {
                if (requestsTeacherMode) {
                    val auth = remember {
                        if (FirebaseApp.getApps(this).isNotEmpty()) FirebaseConnection.auth() else null
                    }
                    val session = rememberAccountSession(auth)
                    if (session.role == AccountRole.TEACHER) {
                        LessonsPage(teacherMode = true)
                    } else {
                        Column(Modifier.padding(24.dp)) {
                            Text(session.message.ifBlank { "Teacher sign-in required." })
                            TextButton(onClick = { finish() }) { Text("Go back") }
                        }
                    }
                } else {
                    LessonsPage(teacherMode = false)
                }
            }
        }
    }
    @Composable
    private fun LessonsPage(teacherMode: Boolean) {
        val context = this
        val uid = FirebaseConnection.auth().currentUser?.uid ?: return
        var editing by remember { mutableStateOf<String?>(null) }
        var saving by remember { mutableStateOf(false) }
        val cloud = remember(uid) { com.studybuddy.app.notifications.userDocument(uid).collection("lessons") }
        val focusId = intent.getIntExtra("lesson_id", -1)
        val prefs = SchoolSchedule.prefs(context)
        var revision by remember { mutableIntStateOf(0) }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var adding by remember { mutableStateOf(false) }
        var name by remember { mutableStateOf("") }
        var teacher by remember { mutableStateOf("") }
        var room by remember { mutableStateOf("") }
        var start by remember { mutableLongStateOf(System.currentTimeMillis() + 600000) }
        var end by remember { mutableLongStateOf(System.currentTimeMillis() + 4200000) }
        var message by remember { mutableStateOf("") }
        DisposableEffect(prefs) {
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> revision++ }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
        val lessons = remember(revision, uid) {
            SchoolSchedule.load(context).filter {
                it.owner == uid && (teacherMode || it.scopeVerified)
            }
        }
        val visible = lessons.sortedWith(compareBy<SchoolLesson> { if (it.id == focusId) 0 else 1 }.thenBy { it.start })
        fun save() {
            if (saving || !teacherMode) return
            if (!SchoolLesson(0, name, teacher, room, start, end).valid(System.currentTimeMillis())) {
                message = "Enter a lesson, teacher and valid future times."
                return
            }
            saving = true
            val ref = editing?.let { cloud.document(it) } ?: cloud.document()
            ref.set(mapOf("name" to name.trim(), "teacher" to teacher.trim(), "room" to room.trim(),
                "start" to start, "end" to end), com.google.firebase.firestore.SetOptions.merge()).addOnCompleteListener {
                saving = false
                if (it.isSuccessful) {
                    editing = null
                    adding = false
                    name = ""
                    message = "Lesson saved."
                } else message = "Could not save the lesson."
            }
        }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            save()
        }
        fun pick(value: Long, update: (Long) -> Unit) {
            val c = Calendar.getInstance().apply { timeInMillis = value }
            DatePickerDialog(context, { _, y, m, d ->
                TimePickerDialog(context, { _, h, minute -> update(Calendar.getInstance().apply { set(y, m, d, h, minute, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis) }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
            }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
        }
        val purple = Color(0xFF6754A7)
        Surface(color = Color(0xFFF6F0FF)) {
            Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                TextButton(onClick = { finish() }) { Text("‹ Back", color = purple) }
                Text(if (teacherMode) "Lesson management" else "My lessons", style = MaterialTheme.typography.headlineMedium, color = Color(0xFF392D57))
                if (teacherMode) Button(onClick = { editing = null; name = ""; adding = !adding }, modifier = Modifier.fillMaxWidth()) { Text(if (adding) "Close form" else "+ Add lesson") }
                if (adding && teacherMode) Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedTextField(name, { name = it }, label = { Text("Lesson name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(teacher, { teacher = it }, label = { Text("Teacher") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedTextField(room, { room = it }, label = { Text("Room") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        OutlinedButton(onClick = { pick(start) { start = it } }, modifier = Modifier.fillMaxWidth()) { Text("Starts · ${SchoolSchedule.time(start)}") }
                        OutlinedButton(onClick = { pick(end) { end = it } }, modifier = Modifier.fillMaxWidth()) { Text("Ends · ${SchoolSchedule.time(end)}") }
                        Button(onClick = {
                            if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                            else save()
                        }, modifier = Modifier.fillMaxWidth()) { Text("Save lesson") }
                    }
                }
                if (message.isNotBlank()) Text(message, color = purple)
                if (Build.VERSION.SDK_INT >= 31 && !SchoolSchedule.exactAllowed(context)) TextButton(onClick = { startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))) }) { Text("Exact alarm access") }
                TextButton(onClick = { startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)) }) { Text("Notification settings") }
                if (lessons.isEmpty()) Text(if (teacherMode) "No lessons yet." else "Assigned lessons will appear here.")
                visible.forEach { lesson ->
                    key(lesson.cloudId) {
                    Card(modifier = Modifier.testTag("lesson-${lesson.cloudId}"), shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = if (now in lesson.start until lesson.end) Color(0xFFE9DFFF) else Color.White)) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (teacherMode) Text("Lesson Information", style = MaterialTheme.typography.titleMedium)
                            Text(lesson.status(now), color = purple, style = MaterialTheme.typography.labelLarge)
                            Text(lesson.name, style = MaterialTheme.typography.titleLarge)
                            Text(lesson.teacher + if (lesson.room.isNotBlank()) " · ${lesson.room}" else "")
                            Text("${SchoolSchedule.time(lesson.start)}\n${SchoolSchedule.time(lesson.end)}")
                            if (teacherMode) {
                                val lessonId = lesson.cloudId.substringAfter('/')
                                val students = LessonEnrollees(uid, lessonId)
                                CourseworkComposer(uid, lessonId, students)
                                TeacherLessonRecords(uid, lessonId)
                                TextButton(onClick = {
                                    editing = lesson.cloudId.substringAfter('/')
                                    name = lesson.name
                                    teacher = lesson.teacher
                                    room = lesson.room
                                    start = lesson.start
                                    end = lesson.end
                                    adding = true
                                }) { Text("Edit lesson") }
                                TextButton(onClick = {
                                    cloud.document(lesson.cloudId.substringAfter('/')).delete().addOnFailureListener {
                                        message = "Could not delete the lesson."
                                    }
                                }) { Text("Delete lesson") }
                            }
                        }
                    }
                    }
                }
            }
        }
    }
}
