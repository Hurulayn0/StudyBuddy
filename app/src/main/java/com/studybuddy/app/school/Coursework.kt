package com.studybuddy.app.school

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.MetadataChanges
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.userDocument
import com.studybuddy.app.notifications.rememberAnnouncements
import com.studybuddy.app.notifications.deliveryLabel
import com.studybuddy.app.notifications.linkedCourseworkDeliveries
import com.studybuddy.app.notifications.AnnouncementImagePicker
import com.studybuddy.app.notifications.announcementImageSaveError
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.PushInboxActivity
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
internal fun StudentChecklist(students: List<DirectoryStudent>, selected: Set<String>, enabled: Boolean, searchable: Boolean = false,
                              onChange: (Set<String>) -> Unit) {
    var search by remember { mutableStateOf("") }
    if (searchable) OutlinedTextField(search, { search = it }, label = { Text("Search by name or email") }, singleLine = true)
    Text("Students")
    Row {
        TextButton(enabled = enabled, onClick = { onChange(students.map { it.id }.toSet()) }) { Text("Select All") }
        TextButton(enabled = enabled, onClick = { onChange(emptySet()) }) { Text("Deselect All") }
    }
    students.filter { !searchable || it.label.contains(search.trim(), true) || it.email.contains(search.trim(), true) }.forEach { student ->
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Checkbox(student.id in selected, modifier = Modifier.testTag("student-${student.id}"), onCheckedChange = {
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
internal fun LessonEnrollees(uid: String, lessonId: String) {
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
}

@Composable
private fun CourseworkComposer(uid: String, lessonId: String, students: List<DirectoryStudent>) {
    val context = LocalContext.current
    var type by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var due by remember { mutableLongStateOf(System.currentTimeMillis() + 86_400_000L) }
    var scheduledFor by remember { mutableStateOf<Date?>(null) }
    var imageJpeg by remember { mutableStateOf<String?>(null) }
    var attachmentBlocked by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(emptySet<String>()) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun open(kind: String) {
        title = ""
        body = ""
        due = System.currentTimeMillis() + 86_400_000L
        scheduledFor = null
        imageJpeg = null
        attachmentBlocked = false
        selected = students.map { it.id }.toSet()
        error = null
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
                AnnouncementImagePicker(imageJpeg, enabled = !saving, onBlocked = { attachmentBlocked = it }) { imageJpeg = it }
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
                    Text("The coursework appears in Tasks when saved. Its notification is sent automatically at the scheduled time.")
                    TextButton(enabled = !saving, onClick = { scheduledFor = null }) { Text("Clear schedule") }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = !saving && !attachmentBlocked && title.isNotBlank() && body.isNotBlank() &&
                recipients.size in 1..200 && due > System.currentTimeMillis() &&
                (scheduledFor?.let { it.after(Date()) && it.before(Date(due)) } ?: true), onClick = {
                saving = true
                error = null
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
                        sendNow = scheduledFor == null, scheduledFor = scheduledFor, imageJpeg = imageJpeg,
                    ))
                }.addOnCompleteListener {
                    saving = false
                    if (it.isSuccessful) type = null
                    else error = if (imageJpeg != null) announcementImageSaveError(it.exception)
                        else "Couldn't save coursework. Check the enrollment and due date."
                }
            }) { Text(if (saving) "Saving…" else if (scheduledFor != null) "Confirm schedule" else "Send Now") }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = { type = null }) { Text("Cancel") } },
    )
}

@Composable
internal fun TeacherCourseworkPage(uid: String) {
    val (announcements, announcementError) = rememberAnnouncements(uid, teacher = true)
    val (roster, directoryMessage) = rememberTeacherStudents(uid)
    var records by remember(uid) { mutableStateOf(emptyList<DocumentSnapshot>()) }
    var lessons by remember(uid) { mutableStateOf(emptyList<DocumentSnapshot>()) }
    var message by remember(uid) { mutableStateOf<String?>("Loading coursework…") }
    var lessonMessage by remember(uid) { mutableStateOf<String?>("Loading lessons…") }
    var selectedLessonId by rememberSaveable(uid) { mutableStateOf<String?>(null) }
    var showLessons by remember(uid) { mutableStateOf(false) }
    var openId by remember(uid) { mutableStateOf<String?>(null) }
    var title by remember(uid) { mutableStateOf("") }
    var body by remember(uid) { mutableStateOf("") }
    var saving by remember(uid) { mutableStateOf(false) }
    var error by remember(uid) { mutableStateOf(false) }
    DisposableEffect(uid) {
        val teacher = userDocument(uid)
        val lessonListener = teacher.collection("lessons").addSnapshotListener { snapshot, failure ->
            lessons = snapshot?.documents.orEmpty().sortedBy { it.getString("name").orEmpty().lowercase() }
            lessonMessage = if (failure != null) "Couldn't load lessons for coursework." else null
        }
        val listener = teacher.collection("coursework").addSnapshotListener { snapshot, failure ->
            records = snapshot?.documents.orEmpty()
            message = if (failure != null) "Couldn't load coursework." else null
        }
        onDispose {
            listener.remove()
            lessonListener.remove()
        }
    }
    val lesson = lessons.firstOrNull { it.id == selectedLessonId } ?: lessons.firstOrNull()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Assignments and exams", style = MaterialTheme.typography.headlineMedium)
        lessonMessage?.let { Text(it) }
        if (lesson == null && lessonMessage == null) Text("Add a lesson before creating coursework.")
        if (lesson != null) {
            Box {
                OutlinedButton(onClick = { showLessons = true }) {
                    Text("For lesson: ${lesson.getString("name").orEmpty()}")
                }
                DropdownMenu(expanded = showLessons, onDismissRequest = { showLessons = false }) {
                    lessons.forEach { option ->
                        DropdownMenuItem(text = { Text(option.getString("name").orEmpty()) }, onClick = {
                            selectedLessonId = option.id
                            showLessons = false
                        })
                    }
                }
            }
            directoryMessage?.let { Text(it) }
            val members = (lesson.get("students") as? List<*>).orEmpty()
            if (directoryMessage == null) key(lesson.id) {
                CourseworkComposer(uid, lesson.id, roster.filter { it.id in members })
            }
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
                        lessons.firstOrNull { it.id == item.getString("lessonId") }?.getString("name")?.let { Text(it) }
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
                        val deliveries = announcements.linkedCourseworkDeliveries(item.id)
                        if (announcementError != null) Text(announcementError)
                        else if (deliveries.isEmpty()) Text("No linked delivery recorded.")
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
    }
}

internal data class CourseworkItem(
    val link: CourseworkLink, val title: String, val body: String, val type: String, val due: Date,
    val done: Boolean = false,
)

internal data class StudentCourseworkState(val items: List<CourseworkItem>, val loading: Boolean, val hasError: Boolean)

@Composable
internal fun rememberStudentCoursework(uid: String): StudentCourseworkState {
    val context = LocalContext.current
    val records = remember(uid) { mutableStateMapOf<String, List<CourseworkItem>>() }
    val errors = remember(uid) { mutableStateMapOf<String, Boolean>() }
    val loaded = remember(uid) { mutableStateMapOf<String, Boolean>() }
    val completed = remember(uid) { mutableStateMapOf<String, Set<String>>() }
    var teacherLoading by remember(uid) { mutableStateOf(true) }
    DisposableEffect(uid) {
        var active = true
        var teachers = emptySet<String>()
        var desiredKeys = emptySet<String>()
        val listeners = mutableMapOf<String, com.google.firebase.firestore.ListenerRegistration>()
        val progressListeners = mutableMapOf<String, com.google.firebase.firestore.ListenerRegistration>()
        val prefs = SchoolSchedule.prefs(context)
        fun refresh() {
            if (!active) return
            val lessons = SchoolSchedule.load(context).filter { it.owner == uid && it.scopeVerified && '/' in it.cloudId }
                .map { it.cloudId }.toSet()
            val queries = mutableMapOf<String, Pair<String, String?>>()
            lessons.forEach { queries[it] = it.substringBefore('/') to it.substringAfter('/') }
            teachers.forEach { queries["standalone:$it"] = it to null }
            desiredKeys = queries.keys.toSet()
            for (removed in listeners.keys.toSet() - desiredKeys) {
                listeners.remove(removed)?.remove(); records.remove(removed); loaded.remove(removed); errors.remove(removed)
            }
            val owners = queries.values.map { it.first }.toSet()
            for (removed in progressListeners.keys.toSet() - owners) {
                progressListeners.remove(removed)?.remove(); completed.remove(removed); errors.remove("progress:$removed")
            }
            for (teacher in owners - progressListeners.keys) {
                progressListeners[teacher] = courseworkProgress(uid, teacher).addSnapshotListener { snapshot, failure ->
                    if (!active) return@addSnapshotListener
                    errors["progress:$teacher"] = failure != null
                    if (snapshot != null) completed[teacher] = snapshot.documents.filter { it.getBoolean("done") == true }.map { it.id }.toSet()
                }
            }
            for ((key, scope) in queries.filterKeys { it !in listeners }) {
                loaded[key] = false
                val (teacher, lesson) = scope
                val collection = userDocument(teacher).collection("coursework")
                val query = if (lesson == null) collection.whereEqualTo("standalone", true) else collection.whereEqualTo("lessonId", lesson)
                listeners[key] = query.whereArrayContains("students", uid)
                    .addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
                        if (!active || key !in desiredKeys || (snapshot?.metadata?.isFromCache == true && failure == null)) return@addSnapshotListener
                        loaded[key] = true
                        errors[key] = failure != null
                        records[key] = snapshot?.documents?.mapNotNull { doc ->
                            CourseworkItem(CourseworkLink(teacher, doc.id), doc.getString("title") ?: return@mapNotNull null,
                                doc.getString("body").orEmpty(), doc.getString("type").orEmpty(), doc.getDate("due") ?: return@mapNotNull null)
                        }.orEmpty()
                    }
            }
        }
        val schedule = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (key == "lessons") refresh() }
        prefs.registerOnSharedPreferenceChangeListener(schedule)
        val discovery = userDocument(uid).collection("teachers").addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, failure ->
            if (!active || (snapshot?.metadata?.isFromCache == true && failure == null)) return@addSnapshotListener
            teacherLoading = false
            errors["teachers"] = failure != null
            teachers = snapshot?.documents?.map { it.id }?.toSet().orEmpty()
            refresh()
        }
        refresh()
        onDispose {
            active = false; discovery.remove(); prefs.unregisterOnSharedPreferenceChangeListener(schedule)
            listeners.values.forEach { it.remove() }; progressListeners.values.forEach { it.remove() }
        }
    }
    val items = records.values.flatten().distinctBy { it.link }.sortedBy { it.due }.map { item ->
        item.copy(done = completed[item.link.teacherUid]?.contains(item.link.id) == true)
    }
    return StudentCourseworkState(items, teacherLoading || loaded.values.any { !it }, errors.values.any { it })
}
@Composable
internal fun StudentCoursework(uid: String, coursework: StudentCourseworkState = rememberStudentCoursework(uid)) {
    val context = LocalContext.current
    var saveError by remember(uid) { mutableStateOf(false) }
    Text("Assignments and exams", style = MaterialTheme.typography.titleLarge)
    when {
        coursework.hasError -> Text("Couldn't load some coursework or completion records.")
        coursework.loading -> Text("Loading coursework…")
        coursework.items.isEmpty() -> Text("No assigned coursework yet.")
    }
    if (saveError) Text("Couldn't update the task.", color = MaterialTheme.colorScheme.error)
    coursework.items.forEach { item -> key(item.link) {
        Card(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Column(Modifier.padding(14.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                Text(item.body)
                Text(if (item.type == "exam") "Exam" else "Assignment", style = MaterialTheme.typography.labelLarge)
                Text("Due " + DateFormat.getDateTimeInstance().format(item.due))
                Text(if (item.done) "Done" else "To do", style = MaterialTheme.typography.labelLarge)
                Row {
                    TextButton(onClick = { context.startActivity(PushInboxActivity.openCoursework(context, uid, item.link)) }) {
                        Text("Open Task")
                    }
                    TextButton(onClick = {
                        saveError = false
                        val done = !item.done
                        setCourseworkDone(uid, item.link, done).addOnCompleteListener { result ->
                            saveError = !result.isSuccessful
                            if (result.isSuccessful && done) AnnouncementNotifications.cancelReminder(context, uid, item.link.reminderId)
                        }
                    }) { Text(if (item.done) "Mark as not done" else "Mark as Done") }
                }
            }
        }
    } }
}
