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
import com.studybuddy.app.notifications.userDocument
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
internal fun TeacherRoster(uid: String) {
    var student by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val roster = rememberTeacherStudents(uid)
    fun change(id: String, add: Boolean) {
        busy = true
        val teacherLink = userDocument(uid).collection("students").document(id)
        val studentLink = userDocument(id).collection("teachers").document(uid)
        teacherLink.firestore.runBatch { batch ->
            if (add) {
                batch.set(teacherLink, emptyMap<String, Any>())
                batch.set(studentLink, emptyMap<String, Any>())
            } else {
                batch.delete(teacherLink)
                batch.delete(studentLink)
            }
        }.addOnCompleteListener {
            busy = false
            if (it.isSuccessful && add) student = ""
            message = if (it.isSuccessful) "" else "Couldn't update enrollment. Check the student UID."
        }
    }
    Text("Student roster", style = MaterialTheme.typography.titleLarge)
    Text("Add students here, then assign them to individual lessons.")
    OutlinedTextField(student, { student = it }, label = { Text("Student UID") }, singleLine = true)
    Button(enabled = !busy && student.trim().matches(Regex("[A-Za-z0-9_-]{1,128}")),
        onClick = { change(student.trim(), true) }) { Text("Enroll student") }
    roster.forEach { id ->
        Text(id)
        TextButton(enabled = !busy, onClick = { change(id, false) }) { Text("Remove student") }
    }
    if (message.isNotEmpty()) Text(message)
}

@Composable
private fun rememberTeacherStudents(uid: String): List<String> {
    var students by remember(uid) { mutableStateOf(emptyList<String>()) }
    DisposableEffect(uid) {
        val listener = userDocument(uid).collection("students").addSnapshotListener { snapshot, _ ->
            students = snapshot?.documents?.map { it.id }.orEmpty()
        }
        onDispose { listener.remove() }
    }
    return students
}

@Composable
internal fun LessonEnrollees(uid: String, lessonId: String): List<String> {
    val roster = rememberTeacherStudents(uid)
    val lesson = remember(uid, lessonId) { userDocument(uid).collection("lessons").document(lessonId) }
    var members by remember(lesson) { mutableStateOf(emptyList<String>()) }
    var open by remember(lesson) { mutableStateOf(false) }
    var error by remember(lesson) { mutableStateOf(false) }
    DisposableEffect(lesson) {
        val listener = lesson.addSnapshotListener { snapshot, failure ->
            members = (snapshot?.get("students") as? List<*>)?.filterIsInstance<String>().orEmpty()
            if (failure != null) error = true
        }
        onDispose { listener.remove() }
    }
    TextButton(onClick = { open = !open }) { Text("Assign students (${members.count { it in roster }})") }
    if (open) {
        if (roster.isEmpty()) Text("Add students to the roster first.")
        roster.forEach { student ->
            Row {
                Checkbox(student in members, onCheckedChange = { checked ->
                    val operation = if (checked) com.google.firebase.firestore.FieldValue.arrayUnion(student)
                        else com.google.firebase.firestore.FieldValue.arrayRemove(student)
                    lesson.update("students", operation).addOnCompleteListener { error = !it.isSuccessful }
                })
                Text(student, Modifier.padding(top = 14.dp))
            }
        }
    }
    if (error) Text("Couldn't update lesson assignments.")
    return members.filter { it in roster }
}

@Composable
internal fun CourseworkComposer(uid: String, lessonId: String, students: List<String>) {
    val context = LocalContext.current
    var type by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var due by remember { mutableLongStateOf(System.currentTimeMillis() + 86_400_000L) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    fun open(kind: String) {
        title = ""
        body = ""
        due = System.currentTimeMillis() + 86_400_000L
        selected = students.toSet()
        error = false
        type = kind
    }
    TextButton(onClick = { open("assignment") }) { Text("New assignment") }
    TextButton(onClick = { open("exam") }) { Text("New exam") }
    val kind = type ?: return
    val recipients = students.filter { it in selected }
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
                students.forEach { id ->
                    Row {
                        Checkbox(id in selected, onCheckedChange = {
                            selected = if (it) selected + id else selected - id
                        }, enabled = !saving)
                        Text(id, modifier = Modifier.padding(top = 14.dp))
                    }
                }
                if (error) Text("Couldn't save coursework. Check the enrollment and due date.")
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && title.isNotBlank() && body.isNotBlank() &&
                recipients.size in 1..200 && due > System.currentTimeMillis(), onClick = {
                saving = true
                error = false
                userDocument(uid).collection("coursework").add(mapOf(
                    "lessonId" to lessonId, "type" to kind, "title" to title.trim(),
                    "body" to body.trim(), "due" to Date(due), "students" to recipients,
                )).addOnCompleteListener {
                    saving = false
                    if (it.isSuccessful) type = null else error = true
                }
            }) { Text(if (saving) "Saving…" else "Save") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = { type = null }) { Text("Cancel") } },
    )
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
