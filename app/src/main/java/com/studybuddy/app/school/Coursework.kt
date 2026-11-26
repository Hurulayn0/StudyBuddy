package com.studybuddy.app.school

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.MetadataChanges
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.userDocument
import com.studybuddy.app.notifications.TeacherAnnouncementComposer
import com.studybuddy.app.notifications.TeacherNotificationHistory
import com.studybuddy.app.notifications.rememberAnnouncements
import com.studybuddy.app.notifications.deliveryLabel
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

internal data class DirectoryStudent(val id: String, val name: String, val email: String) {
    val label get() = name.ifBlank { email }.ifBlank { "Student profile unavailable" }
}

@Composable
internal fun rememberTeacherStudents(uid: String, enrolledOnly: Boolean = false): Pair<List<DirectoryStudent>, String?> {
    var students by remember(uid) { mutableStateOf(emptyList<DirectoryStudent>()) }
    var message by remember(uid) { mutableStateOf<String?>("Loading students...") }
    var enrolled by remember(uid, enrolledOnly) { mutableStateOf<Set<String>?>(null) }
    var enrollmentError by remember(uid, enrolledOnly) { mutableStateOf(false) }
    DisposableEffect(uid, enrolledOnly) {
        val enrollmentListener = if (enrolledOnly) userDocument(uid).collection("students")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
                enrollmentError = error != null
                if (snapshot?.metadata?.isFromCache == false) enrolled = snapshot.documents.map { it.id }.toSet()
            } else null
        val listener = FirebaseConnection.firestore().document("directories/students")
            .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            if (snapshot?.metadata?.isFromCache == true && error == null) return@addSnapshotListener
            val directory = snapshot?.get("members") as? Map<*, *>
            students = directory.orEmpty().mapNotNull { (key, value) ->
                val id = key as? String ?: return@mapNotNull null
                val profile = value as? Map<*, *> ?: return@mapNotNull null
                DirectoryStudent(id, profile["name"] as? String ?: "", profile["email"] as? String ?: "")
            }.sortedBy { it.label.lowercase() }
            message = if (error != null || directory == null) "Student directory unavailable. Contact your administrator." else null
        }
        onDispose {
            listener.remove()
            enrollmentListener?.remove()
        }
    }
    if (!enrolledOnly) return students to message
    val links = enrolled
    return students.filter { links?.contains(it.id) == true } to (message ?: when {
        enrollmentError -> "Couldn't load student assignments."
        links == null -> "Loading student assignments..."
        else -> null
    })
}

private fun assignLessonStudents(uid: String, lesson: com.google.firebase.firestore.DocumentReference,
                                 members: List<String>, added: List<String>) =
    added.chunked(10).fold(Tasks.forResult<Void>(null)) { pending, batch ->
        pending.onSuccessTask {
            Tasks.whenAll(batch.map { student ->
                val roster = userDocument(uid).collection("students").document(student)
                val discovery = userDocument(student).collection("teachers").document(uid)
                lesson.firestore.runTransaction { transaction ->
                    if (!transaction.get(roster).exists()) {
                        transaction.set(roster, mapOf("lessonAssignment" to true))
                        transaction.set(discovery, emptyMap<String, Any>())
                    }
                    Unit
                }
            })
        }
    }.onSuccessTask { lesson.update("students", members) }

@Composable
internal fun StudentChecklist(students: List<DirectoryStudent>, selected: Set<String>, enabled: Boolean,
                              onChange: (Set<String>) -> Unit) {
    var search by remember { mutableStateOf("") }
    OutlinedTextField(search, { search = it }, label = { Text("Search by name or email") }, singleLine = true)
    Row {
        TextButton(enabled = enabled, onClick = { onChange(students.map { it.id }.toSet()) }) { Text("Select All") }
        TextButton(enabled = enabled, onClick = { onChange(emptySet()) }) { Text("Deselect All") }
    }
    students.filter { it.label.contains(search.trim(), true) || it.email.contains(search.trim(), true) }.forEach { student ->
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(student.id in selected, onCheckedChange = {
                onChange(if (it) selected + student.id else selected - student.id)
            }, enabled = enabled)
            Column {
                Text(student.label)
                if (student.email.isNotBlank() && student.email != student.label) Text(student.email)
            }
        }
    }
}

@Composable
internal fun LessonEnrollees(uid: String, lessonId: String): List<DirectoryStudent> {
    val (roster, directoryMessage) = rememberTeacherStudents(uid)
    val lesson = remember(uid, lessonId) { userDocument(uid).collection("lessons").document(lessonId) }
    var members by remember(lesson) { mutableStateOf(emptyList<String>()) }
    var open by remember(lesson) { mutableStateOf(false) }
    var ready by remember(lesson) { mutableStateOf(false) }
    var saving by remember(lesson) { mutableStateOf(false) }
    var error by remember(lesson) { mutableStateOf<String?>(null) }
    var selected by remember(lesson) { mutableStateOf(emptySet<String>()) }
    DisposableEffect(lesson) {
        val listener = lesson.addSnapshotListener { snapshot, failure ->
            members = (snapshot?.get("students") as? List<*>)?.filterIsInstance<String>().orEmpty()
            ready = snapshot?.exists() == true
            if (failure != null) error = "Couldn't load lesson assignments."
        }
        onDispose { listener.remove() }
    }
    val assigned = roster.filter { it.id in members }
    Text("Assigned Students", style = MaterialTheme.typography.titleMedium)
    directoryMessage?.let { Text(it) }
    assigned.forEach { Text(it.label) }
    if (members.size > assigned.size) Text("Some previous assignments are outside the current directory.")
    if (ready && members.isEmpty()) Text("No students assigned.")
    TextButton(enabled = ready && directoryMessage == null, onClick = {
        selected = assigned.map { it.id }.toSet()
        error = null
        open = true
    }) { Text("Select Students") }
    if (open) AlertDialog(
        onDismissRequest = { if (!saving) open = false },
        title = { Text("Select Students") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                if (roster.isEmpty()) Text("No active student profiles are in the directory.")
                StudentChecklist(roster, selected, !saving) { selected = it }
                error?.let { Text(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && directoryMessage == null && selected.size <= 200, onClick = {
                saving = true
                val next = roster.filter { it.id in selected }.map { it.id }
                assignLessonStudents(uid, lesson, next, next.filterNot { it in members }).addOnCompleteListener {
                    saving = false
                    if (it.isSuccessful) open = false else error = "Couldn't save lesson assignments."
                }
            }) { Text(if (saving) "Saving..." else "Save students") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = { open = false }) { Text("Cancel") } }
    ) else error?.let { Text(it) }
    return assigned
}

@Composable
internal fun CourseworkComposer(uid: String, lessonId: String, students: List<DirectoryStudent>) {
    val context = LocalContext.current
    var type by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var due by remember { mutableLongStateOf(System.currentTimeMillis() + 86_400_000L) }
    var scheduledFor by remember { mutableStateOf<Date?>(null) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun open(kind: String) {
        title = ""
        body = ""
        due = System.currentTimeMillis() + 86_400_000L
        scheduledFor = null
        selected = students.map { it.id }.toSet()
        error = false
        type = kind
    }
    TextButton(onClick = { open("assignment") }) { Text("New assignment") }
    TextButton(onClick = { open("exam") }) { Text("New exam") }
    val kind = type ?: return
    val recipients = students.filter { it.id in selected }.map { it.id }
    AlertDialog(
        onDismissRequest = { if (!saving) type = null },
        title = { Text(if (kind == "exam") "New exam" else "New assignment") },
        text = {
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(title, { title = it.take(120) }, label = { Text("Title") }, enabled = !saving)
                OutlinedTextField(body, { body = it.take(2000) }, label = { Text("Description") }, enabled = !saving)
                TextButton(enabled = !saving, onClick = {
                    val date = Calendar.getInstance().apply { timeInMillis = due }
                    DatePickerDialog(context, { _, y, m, d ->
                        TimePickerDialog(context, { _, h, min ->
                            date.set(y, m, d, h, min, 0)
                            date.set(Calendar.MILLISECOND, 0)
                            due = date.timeInMillis
                        }, date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE), true).show()
                    }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).show()
                }) { Text(DateFormat.getDateTimeInstance().format(Date(due))) }
                if (students.isEmpty()) Text("Assign a student to this lesson first.")
                StudentChecklist(students, selected, !saving) { selected = it }
                Text("${recipients.size} recipients")
                TextButton(enabled = !saving, onClick = {
                    val date = Calendar.getInstance().apply { scheduledFor?.let { time = it } }
                    DatePickerDialog(context, { _, y, m, d ->
                        TimePickerDialog(context, { _, h, min ->
                            date.set(y, m, d, h, min, 0)
                            date.set(Calendar.MILLISECOND, 0)
                            scheduledFor = date.time
                        }, date.get(Calendar.HOUR_OF_DAY), date.get(Calendar.MINUTE), true).show()
                    }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).show()
                }) { Text("Schedule notification") }
                scheduledFor?.let {
                    Text(DateFormat.getDateTimeInstance().format(it) + " (" + java.util.TimeZone.getDefault().id + ")")
                    Text("The desktop sender needs to be online. The coursework will appear in Student Tasks when saved.")
                    TextButton(enabled = !saving, onClick = { scheduledFor = null }) { Text("Clear schedule") }
                }
                if (error) Text("Couldn't save coursework. Check the enrollment and due date.")
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && title.isNotBlank() && body.isNotBlank() &&
                recipients.size in 1..200 && due > System.currentTimeMillis() &&
                (scheduledFor?.let { it.after(Date()) && it.before(Date(due)) } ?: true), onClick = {
                saving = true
                error = false
                val teacher = userDocument(uid)
                val coursework = teacher.collection("coursework").document()
                val announcement = teacher.collection("announcements").document(coursework.id)
                teacher.firestore.runBatch { batch ->
                    batch.set(coursework, mapOf(
                        "lessonId" to lessonId, "type" to kind, "title" to title.trim(),
                        "body" to body.trim(), "due" to Date(due), "students" to recipients,
                        "createdAt" to com.google.firebase.firestore.FieldValue.serverTimestamp(),
                    ))
                    batch.set(announcement, com.studybuddy.app.notifications.announcementFields(
                        title, body, kind, recipients, "coursework", coursework.id, lessonId, Date(due),
                        sendNow = scheduledFor == null, scheduledFor = scheduledFor,
                    ))
                }.addOnCompleteListener {
                    saving = false
                    if (it.isSuccessful) type = null else error = true
                }
            }) { Text(if (saving) "Saving…" else if (scheduledFor != null) "Confirm schedule" else "Send Now") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = { type = null }) { Text("Cancel") } },
    )
}

@Composable
internal fun TeacherLessonRecords(uid: String, lessonId: String) {
    val (announcements, announcementError) = rememberAnnouncements(uid, teacher = true)
    var records by remember(uid, lessonId) { mutableStateOf(emptyList<com.google.firebase.firestore.DocumentSnapshot>()) }
    var message by remember(uid, lessonId) { mutableStateOf<String?>("Loading coursework...") }
    var compose by remember(lessonId) { mutableStateOf(false) }
    var openId by remember(lessonId) { mutableStateOf<String?>(null) }
    var title by remember(lessonId) { mutableStateOf("") }
    var body by remember(lessonId) { mutableStateOf("") }
    var saving by remember(lessonId) { mutableStateOf(false) }
    var error by remember(lessonId) { mutableStateOf(false) }
    val (roster) = rememberTeacherStudents(uid)
    DisposableEffect(uid, lessonId) {
        val listener = userDocument(uid).collection("coursework").whereEqualTo("lessonId", lessonId)
            .addSnapshotListener { snapshot, failure ->
                records = snapshot?.documents.orEmpty()
                message = if (failure != null) "Couldn't load lesson coursework." else null
            }
        onDispose { listener.remove() }
    }
    val ids = records.map { it.id }.toSet()
    val history = announcements.filter {
        it.lessonId == lessonId ||
            (it.linkKind == "lesson" && it.linkId == lessonId) ||
            (it.linkKind == "coursework" && it.linkId in ids)
    }
    message?.let { Text(it) }
    for ((kind, section) in listOf("assignment" to "Assignments", "exam" to "Exams")) {
        Text(section, style = MaterialTheme.typography.titleMedium)
        val items = records.filter { it.getString("type") == kind }.sortedBy { it.getDate("due") }
        if (items.isEmpty() && message == null) Text("No ${section.lowercase()} yet.")
        items.forEach { item ->
            Card(onClick = {
                title = item.getString("title").orEmpty()
                body = item.getString("body").orEmpty()
                error = false
                openId = item.id
            }, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text(item.getString("title").orEmpty())
                    item.getDate("due")?.let { Text(DateFormat.getDateTimeInstance().format(it)) }
                }
            }
        }
    }
    records.firstOrNull { it.id == openId }?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!saving) openId = null },
            title = { Text(if (item.getString("type") == "exam") "Exam" else "Assignment") },
            text = {
                Column(Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState())) {
                    OutlinedTextField(title, { title = it.take(120) }, label = { Text("Title") }, enabled = !saving)
                    OutlinedTextField(body, { body = it.take(2000) }, label = { Text("Description") }, enabled = !saving)
                    item.getDate("createdAt")?.let { Text("Created " + DateFormat.getDateTimeInstance().format(it)) }
                    item.getDate("due")?.let { Text("Due " + DateFormat.getDateTimeInstance().format(it)) }
                    val recipients = (item.get("students") as? List<*>).orEmpty()
                    Text("Recipients (${recipients.size})")
                    roster.filter { it.id in recipients }.forEach { Text(it.label) }
                    val deliveries = history.filter { it.linkKind == "coursework" && it.linkId == item.id }
                    if (deliveries.isEmpty()) Text("No linked delivery recorded.")
                    deliveries.forEach { delivery ->
                        Text(delivery.deliveryLabel())
                    }
                    if (error) Text("Couldn't update the coursework.")
                }
            },
            confirmButton = {
                TextButton(enabled = !saving && title.isNotBlank() && body.isNotBlank(), onClick = {
                    saving = true
                    item.reference.update(mapOf("title" to title.trim(), "body" to body.trim())).addOnCompleteListener {
                        saving = false
                        error = !it.isSuccessful
                        if (it.isSuccessful) openId = null
                    }
                }) { Text("Save changes") }
            },
            dismissButton = {
                Row {
                    TextButton(enabled = !saving, onClick = { openId = null }) { Text("Close") }
                    TextButton(enabled = !saving, onClick = {
                        saving = true
                        item.reference.delete().addOnCompleteListener {
                            saving = false
                            error = !it.isSuccessful
                            if (it.isSuccessful) openId = null
                        }
                    }) { Text("Delete coursework") }
                }
            },
        )
    }
    val general = history.filter { it.type == com.studybuddy.app.notifications.AnnouncementType.GENERAL }
    TeacherNotificationHistory(uid, general, announcementError, heading = "Announcements")
    TextButton(onClick = { compose = !compose }) { Text(if (compose) "Close composer" else "New announcement") }
    if (compose) TeacherAnnouncementComposer(uid, lessonId) { compose = false }
    TeacherNotificationHistory(uid, history, announcementError)
}

private data class CourseworkItem(val title: String, val body: String, val type: String, val due: Date, val lesson: String)

@Composable
internal fun StudentCoursework(uid: String) {
    val context = LocalContext.current
    val records = remember(uid) { mutableStateMapOf<String, List<CourseworkItem>>() }
    val errors = remember(uid) { mutableStateMapOf<String, Boolean>() }
    var loading by remember(uid) { mutableStateOf(true) }
    DisposableEffect(uid) {
        val listeners = mutableMapOf<String, com.google.firebase.firestore.ListenerRegistration>()
        val prefs = SchoolSchedule.prefs(context)
        fun updateLessons() {
            val lessons = SchoolSchedule.load(context).filter { it.owner == uid && it.scopeVerified && '/' in it.cloudId }
                .map { it.cloudId }.toSet()
            for (removed in listeners.keys.toSet() - lessons) {
                listeners.remove(removed)?.remove()
                records.remove(removed)
                errors.remove(removed)
            }
            for (lesson in lessons - listeners.keys) {
                listeners[lesson] = userDocument(lesson.substringBefore('/')).collection("coursework")
                    .whereEqualTo("lessonId", lesson.substringAfter('/')).whereArrayContains("students", uid)
                    .addSnapshotListener(com.google.firebase.firestore.MetadataChanges.INCLUDE) { result, failure ->
                        if (lesson !in listeners || result?.metadata?.isFromCache == true) return@addSnapshotListener
                        errors[lesson] = failure != null
                        records[lesson] = result?.documents?.mapNotNull { doc ->
                            CourseworkItem(doc.getString("title") ?: return@mapNotNull null,
                                doc.getString("body").orEmpty(), doc.getString("type").orEmpty(),
                                doc.getDate("due") ?: return@mapNotNull null,
                                lesson)
                        }.orEmpty()
                    }
            }
            loading = false
        }
        val schedule = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "lessons") updateLessons()
        }
        prefs.registerOnSharedPreferenceChangeListener(schedule)
        updateLessons()
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(schedule)
            listeners.values.forEach { it.remove() }
            listeners.clear()
        }
    }
    Text("Assignments and exams", style = MaterialTheme.typography.titleLarge)
    val items = records.values.flatten().sortedBy { it.due }
    when {
        errors.values.any { it } -> Text("Couldn't load some coursework.")
        loading -> Text("Loading coursework…")
        items.isEmpty() -> Text("No assigned coursework yet.")
    }
    items.forEach { item ->
        val lesson = SchoolSchedule.load(context).firstOrNull { it.owner == uid && it.cloudId == item.lesson }
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text(item.body)
                Text((if (item.type == "exam") "Exam" else "Assignment") + " · " +
                    DateFormat.getDateTimeInstance().format(item.due))
                if (lesson != null) TextButton(onClick = {
                    context.startActivity(android.content.Intent(context, SchoolLessonsActivity::class.java)
                        .putExtra("lesson_id", lesson.id))
                }) { Text("Open lesson: ${lesson.name}") }
            }
        }
    }
}
