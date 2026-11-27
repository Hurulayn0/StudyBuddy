package com.studybuddy.app.notifications

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.google.firebase.firestore.FieldValue
import com.studybuddy.app.school.StudentChecklist
import com.studybuddy.app.school.rememberTeacherStudents
import java.text.DateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.Calendar
import java.util.Date

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun TeacherAnnouncementComposer(uid: String, fixedLessonId: String? = null, onDraftSaved: () -> Unit) {
    val context = LocalContext.current
    val collection = remember(uid) { userDocument(uid).collection("announcements") }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(AnnouncementType.GENERAL) }
    val (roster, directoryMessage) = rememberTeacherStudents(uid, enrolledOnly = true)
    var scheduledTimeMillis by rememberSaveable { mutableStateOf<Long?>(null) }
    var selected by rememberSaveable(uid) { mutableStateOf(arrayListOf<String>()) }
    var audience by rememberSaveable(fixedLessonId) { mutableStateOf(if (fixedLessonId == null) "all" else "lesson") }
    var selectedLink by rememberSaveable(fixedLessonId) { mutableStateOf(fixedLessonId?.let { "lesson/$it" }) }
    var linkMenu by remember { mutableStateOf(false) }
    val links = remember(uid) { mutableStateMapOf<String, String>() }
    val linkMembers = remember(uid) { mutableStateMapOf<String, List<String>>() }
    val courseworkLessons = remember(uid) { mutableStateMapOf<String, String>() }
    val dueDates = remember(uid) { mutableStateMapOf<String, Date>() }
    DisposableEffect(uid) {
        val subscriptions = mapOf("lesson" to "lessons", "coursework" to "coursework").map { (kind, path) ->
            userDocument(uid).collection(path).addSnapshotListener { snapshot, _ ->
                links.keys.filter { it.startsWith("$kind/") }.forEach {
                    links.remove(it)
                    linkMembers.remove(it)
                    courseworkLessons.remove(it)
                    dueDates.remove(it)
                }
                snapshot?.documents?.forEach { doc ->
                    val label = if (kind == "lesson") "Lesson: ${doc.getString("name").orEmpty()}"
                    else "${AnnouncementType.fromFirestore(doc.getString("type")).label}: ${doc.getString("title").orEmpty()}"
                    val key = "$kind/${doc.id}"
                    links[key] = label
                    linkMembers[key] = (doc.get("students") as? List<*>)?.filterIsInstance<String>().orEmpty()
                    doc.getString("lessonId")?.let { courseworkLessons[key] = it }
                    doc.getDate("due")?.let { dueDates[key] = it }
                }
            }
        }
        onDispose { subscriptions.forEach { it.remove() } }
    }
    var saving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }

    val link = selectedLink
    val lessonId = link?.let { if (it.startsWith("lesson/")) it.substringAfter('/') else courseworkLessons[it] }
    val allowed = roster.filter {
        link == null || (it.id in linkMembers[link].orEmpty() && it.id in linkMembers["lesson/$lessonId"].orEmpty())
    }
    val recipients = allowed.filter { audience != "selected" || it.id in selected }.map { it.id }
    val valid = !saving && directoryMessage == null && title.isNotBlank() && body.isNotBlank() &&
        recipients.size in 1..200 && (link == null || link in links) && (audience != "lesson" || lessonId != null)

    fun save(sendNow: Boolean, schedule: Date? = null) {
        saving = true
        feedback = ""
        collection.document().set(announcementFields(
            title, body, type.wireValue, recipients, link?.substringBefore('/'), link?.substringAfter('/'),
            lessonId, dueDates[link], sendNow, schedule,
        )).addOnCompleteListener { task ->
            saving = false
            if (task.isSuccessful) {
                title = ""
                body = ""
                type = AnnouncementType.GENERAL
                scheduledTimeMillis = null
                onDraftSaved()
            } else feedback = "Couldn't save the announcement."
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("New announcement", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(),
            label = { Text("Title") }, singleLine = true, enabled = !saving)
        OutlinedTextField(body, { body = it.take(2000) }, Modifier.fillMaxWidth(),
            label = { Text("Description") }, minLines = 3, enabled = !saving)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AnnouncementType.entries.forEach { option ->
                FilterChip(
                    selected = type == option,
                    enabled = !saving,
                    onClick = { type = option },
                    label = { Text(if (option == AnnouncementType.GENERAL) "General" else option.label) },
                )
            }
        }
        if (fixedLessonId == null) Box {
            OutlinedButton(enabled = !saving, onClick = { linkMenu = true }) {
                Text(links[selectedLink] ?: "Link a lesson, assignment or exam")
            }
            DropdownMenu(linkMenu, { linkMenu = false }) {
                DropdownMenuItem(text = { Text("No linked record") }, onClick = {
                    selectedLink = null
                    if (audience == "lesson") audience = "all"
                    linkMenu = false
                })
                links.entries.sortedBy { it.value }.forEach { (key, label) ->
                    DropdownMenuItem(text = { Text(label) }, onClick = {
                        selectedLink = key
                        linkMenu = false
                    })
                }
            }
        }
        directoryMessage?.let { Text(it) }
        FlowRow {
            if (link == null) FilterChip(audience == "all", { audience = "all" }, { Text("All Students") }, enabled = !saving)
            if (lessonId != null) FilterChip(audience != "selected", { audience = "lesson" }, { Text("Students in Selected Lesson") }, enabled = !saving)
            FilterChip(audience == "selected", { audience = "selected" }, { Text("Selected Students") }, enabled = !saving)
        }
        if (audience == "selected") StudentChecklist(allowed, selected.toSet(), !saving) { selected = ArrayList(it) }
        Text("${recipients.size} recipients")
        if (allowed.isEmpty() && directoryMessage == null) Text("No eligible students for this announcement.")
        FlowRow {
            TextButton(enabled = valid, onClick = { save(false) }) { Text("Save draft") }
            Button(enabled = valid, onClick = { save(true) }) { Text("Send Now") }
            TextButton(enabled = valid, onClick = {
                val initial = ZonedDateTime.now()
                DatePickerDialog(context, { _, year, month, day ->
                    TimePickerDialog(context, { _, hour, minute ->
                        scheduledTimeMillis = scheduledAnnouncementTime(
                            LocalDate.of(year, month + 1, day), LocalTime.of(hour, minute), initial.zone,
                        ).time
                    }, initial.hour, initial.minute, true).show()
                }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
            }) { Text("Schedule") }
        }
        scheduledTimeMillis?.let { millis ->
            val date = Date(millis)
            Text("Scheduled for " + formatDate(date) + " (" + java.util.TimeZone.getDefault().id + ")")
            Text("Scheduled notification will be sent automatically, even when your computer is offline.")
            TextButton(enabled = valid && date.after(Date()), onClick = { save(false, date) }) { Text("Confirm schedule") }
        }
        if (feedback.isNotBlank()) Text(feedback)
    }
}

@Composable
internal fun TeacherNotificationHistory(uid: String, items: List<Announcement>, loadError: String?,
                                        heading: String = "Notification History") {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf(false) }
    var deleteId by rememberSaveable(uid) { mutableStateOf<String?>(null) }
    var deleteError by remember(uid) { mutableStateOf(false) }
    val (roster) = rememberTeacherStudents(uid)
    val drafts = items.filter { it.status == "draft" }
    val history = items.filter { it.status != "draft" }.sortedByDescending { it.submittedAt ?: it.createdAt }

    loadError?.let { Text(it) }
    if (drafts.isNotEmpty()) {
        Text("Drafts", style = MaterialTheme.typography.titleLarge)
        drafts.forEach { item -> TeacherHistoryCard(item) { selectedId = item.id; sendError = false } }
    }
    Text(heading, style = MaterialTheme.typography.titleLarge)
    if (deleteError) Text("Couldn't delete the announcement from your history.", color = MaterialTheme.colorScheme.error)
    if (history.isEmpty() && loadError == null) Text("No announcements have been submitted yet.")
    history.forEach { item ->
        key(item.id) {
            val open = { selectedId = item.id; sendError = false }
            if (item.canHideFromTeacherHistory()) {
                DismissibleTeacherHistoryCard(item, onDelete = { deleteId = item.id }, onClick = open)
            } else {
                TeacherHistoryCard(item, onClick = open)
            }
        }
    }

    items.firstOrNull { it.id == deleteId && it.canHideFromTeacherHistory() }?.let { item ->
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("Delete from history?") },
            text = { Text("Students will keep this announcement.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteId = null
                    deleteError = false
                    userDocument(uid).collection("announcements").document(item.id)
                        .update("hiddenFromTeacherHistory", true)
                        .addOnFailureListener { deleteError = true }
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } },
        )
    }

    items.firstOrNull { it.id == selectedId }?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!submitting) selectedId = null },
            title = { Text(item.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.body)
                    Text(item.type.label)
                    item.createdAt?.let { Text("Created " + formatDate(it)) }
                    item.due?.let { Text("Due " + formatDate(it)) }
                    item.scheduledFor?.let { Text("Scheduled for " + formatDate(it)) }
                    item.sendDateLabel()?.let { Text(it) }
                    if (item.pushSentAt != null && item.submittedAt != null) {
                        Text("Submitted " + formatDate(item.submittedAt))
                    }
                    Text(item.deliveryLabel())
                    val names = roster.associate { it.id to it.label }
                    item.recipients?.let { ids ->
                        Text("Recipients (${ids.size})")
                        ids.mapNotNull(names::get).forEach { Text(it) }
                        val unavailable = ids.count { it !in names }
                        if (unavailable > 0) Text("$unavailable previous recipients outside the current directory")
                    } ?: Text("Recipients: all enrolled students")
                    if (item.status == "delivered") {
                        Text("Student inboxes: ${item.recipientCount}")
                        Text("Pushes accepted by FCM: ${item.pushAccepted}")
                        Text("Unconfirmed pushes: ${item.pushUnconfirmed}")
                        item.recipientsWithPush?.let { Text("Students with an accepted push: $it") }
                    }
                    if (sendError) Text("Couldn't submit this draft.", color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                if (item.status == "draft" || (item.retryable && item.status in listOf("rejected", "delivered"))) {
                    TextButton(enabled = !submitting, onClick = {
                        submitting = true
                        sendError = false
                        userDocument(uid).collection("announcements").document(item.id).update(mapOf(
                            "status" to "queued", "sentAt" to FieldValue.serverTimestamp(),
                        )).addOnCompleteListener { task ->
                            submitting = false
                            sendError = !task.isSuccessful
                        }
                    }) { Text(if (submitting) "Submitting…" else if (item.retryable) "Retry failed delivery" else "Send Now") }
                }
            },
            dismissButton = {
                TextButton(enabled = !submitting, onClick = { selectedId = null }) { Text("Close") }
            },
        )
    }
}

@Composable
private fun DismissibleTeacherHistoryCard(item: Announcement, onDelete: () -> Unit, onClick: () -> Unit) {
    val requestDelete by rememberUpdatedState(onDelete)
    val swipe = rememberSwipeToDismissBoxState(confirmValueChange = { value ->
        if (value == SwipeToDismissBoxValue.Settled) true else {
            requestDelete()
            false
        }
    })
    SwipeToDismissBox(
        state = swipe,
        modifier = Modifier.clip(CardDefaults.shape).semantics {
            customActions = listOf(CustomAccessibilityAction("Delete from history") {
                requestDelete()
                true
            })
        },
        backgroundContent = {
            if (swipe.dismissDirection != SwipeToDismissBoxValue.Settled) {
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.errorContainer).padding(horizontal = 16.dp),
                    contentAlignment = if (swipe.dismissDirection == SwipeToDismissBoxValue.StartToEnd) {
                        Alignment.CenterStart
                    } else {
                        Alignment.CenterEnd
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        },
    ) { TeacherHistoryCard(item, onClick) }
}

@Composable
private fun TeacherHistoryCard(item: Announcement, onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            Text(item.body, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.type.label, style = MaterialTheme.typography.labelLarge)
            item.sendDateLabel()?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            Text(item.deliveryLabel(), style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun formatDate(date: Date): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT, java.util.Locale.ENGLISH).format(date)

private fun Announcement.sendDateLabel(): String? = when {
    pushSentAt != null -> "First FCM acceptance " + formatDate(pushSentAt)
    completedAt != null -> "Processed " + formatDate(completedAt)
    status == "scheduled" && scheduledFor != null -> "Scheduled for " + formatDate(scheduledFor)
    submittedAt != null -> "Submitted " + formatDate(submittedAt)
    createdAt != null -> "Created " + formatDate(createdAt)
    else -> null
}

internal fun Announcement.deliveryLabel(): String = when (status) {
    "draft" -> "Draft"
    "queued" -> "Pending · Waiting for delivery"
    "scheduled" -> "Pending · Scheduled"
    "rejected" -> "Failed · Check teacher access and student assignments"
    "delivered" -> when {
        recipientCount == 0L -> "Failed · No eligible recipients"
        pushAccepted == 0L && pushUnconfirmed > 0L -> "Partial · Inbox saved, push unconfirmed"
        pushAccepted == 0L -> "Partial · Inbox saved, no registered devices"
        pushUnconfirmed > 0L || (recipientsWithPush != null && recipientsWithPush < recipientCount) ||
            (intendedRecipientCount != null && recipientCount < intendedRecipientCount) ->
            "Partial · FCM accepted some deliveries"
        recipientsWithPush == null && recipientCount > 1 -> "Partial · FCM coverage unavailable"
        else -> "Sent · FCM accepted"
    }
    else -> "Status unavailable"
}

@Composable
internal fun AnnouncementCard(item: Announcement, onOpen: (() -> Unit)? = null, actions: @Composable ColumnScope.() -> Unit) {
    val cardModifier = Modifier.fillMaxWidth()
    Card(if (onOpen == null) cardModifier else cardModifier.clickable(onClick = onOpen)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleMedium)
            Text(item.body)
            Text(item.type.label, style = MaterialTheme.typography.labelLarge)
            actions()
        }
    }
}

@Composable
internal fun StudentAnnouncements(uid: String, items: List<Announcement>, error: String?) {
    val context = LocalContext.current
    var reminderId by rememberSaveable { mutableStateOf<String?>(null) }
    var updateError by remember { mutableStateOf(false) }
    if (updateError) Text("Couldn't update read status.")
    Text("Teacher announcements", style = MaterialTheme.typography.titleLarge)
    if (error != null) Text(error)
    else if (items.isEmpty()) Text("No announcements yet.")
    items.forEach { item ->
        val open = {
            context.startActivity(Intent(context, PushInboxActivity::class.java)
                .putExtra("uid", uid).putExtra("announcement_id", item.id))
        }
        AnnouncementCard(item, onOpen = open) {
            TextButton(onClick = {
                userDocument(uid).collection("inbox").document(item.id).update("read", !item.read)
                    .addOnCompleteListener { updateError = !it.isSuccessful }
            }) { Text(if (item.read) "Mark unread" else "Mark read") }
            TextButton(onClick = open) { Text("Open announcement") }
            TextButton(onClick = { reminderId = item.id }) { Text("Schedule or edit reminder") }
        }
        Spacer(Modifier.height(8.dp))
    }
    AnnouncementPermissionButton()
    if (items.isNotEmpty()) {
        OutlinedButton(onClick = { reminderId = items.first().id }) { Text("Schedule an announcement reminder") }
    }
    reminderId?.let { id ->
        AnnouncementReminderDialog(uid, items, id) { reminderId = null }
    }
}

@Composable
internal fun AnnouncementPermissionButton() {
    val context = LocalContext.current
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val manager = remember(context) { androidx.core.app.NotificationManagerCompat.from(context) }
    var allowed by remember(context) { mutableStateOf(manager.areNotificationsEnabled()) }
    DisposableEffect(owner, manager) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) allowed = manager.areNotificationsEnabled()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = manager.areNotificationsEnabled()
    }
    if (!allowed) Text("Android notifications are off. Announcements will still appear in this inbox.")
    TextButton(onClick = {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }
    }) { Text("Announcement notification settings") }
}

@Composable
internal fun AnnouncementReminderDialog(
    uid: String,
    items: List<Announcement>,
    initialId: String,
    dismiss: () -> Unit,
) {
    val context = LocalContext.current
    var id by rememberSaveable(initialId) { mutableStateOf(initialId) }
    var expanded by remember { mutableStateOf(false) }
    fun initialTime(announcementId: String): Long =
        AnnouncementNotifications.scheduledAt(context, uid, announcementId).takeIf { it > 0 }
            ?: (System.currentTimeMillis() + 10 * 60_000)
    var at by rememberSaveable { mutableLongStateOf(initialTime(initialId)) }
    var feedback by rememberSaveable { mutableStateOf("") }
    val item = items.firstOrNull { it.id == id }
    val displayTime = DateFormat.getDateTimeInstance().format(Date(at))

    fun schedule() {
        if (item == null || at <= System.currentTimeMillis()) {
            feedback = "Choose an announcement and a time in the future."
            return
        }
        if (!AnnouncementNotifications.canNotify(context)) {
            feedback = "Allow notifications to schedule a reminder."
            return
        }
        val exact = AnnouncementNotifications.schedule(context, uid, id, at)
        feedback = if (exact) "Reminder scheduled for $displayTime"
            else "Reminder scheduled. It may be delayed without exact alarm access."
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) schedule() else feedback = "Notification permission was denied."
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Announcement reminder") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { expanded = true }) { Text(item?.title ?: "Choose an announcement") }
                    DropdownMenu(expanded, { expanded = false }) {
                        items.forEach { announcement ->
                            DropdownMenuItem(text = { Text(announcement.title) }, onClick = {
                                id = announcement.id
                                at = initialTime(announcement.id)
                                expanded = false
                                feedback = ""
                            })
                        }
                    }
                }
                Text(displayTime)
                TextButton(onClick = {
                    AnnouncementNotifications.cancelReminder(context, uid, id)
                    feedback = "Reminder cancelled."
                }) { Text("Cancel scheduled reminder") }
                OutlinedButton(onClick = {
                    val time = Calendar.getInstance().apply { timeInMillis = at }
                    DatePickerDialog(context, { _, year, month, day ->
                        time.set(Calendar.YEAR, year)
                        time.set(Calendar.MONTH, month)
                        time.set(Calendar.DAY_OF_MONTH, day)
                        at = time.timeInMillis
                        feedback = ""
                    }, time.get(Calendar.YEAR), time.get(Calendar.MONTH), time.get(Calendar.DAY_OF_MONTH)).show()
                }) { Text("Choose date") }
                OutlinedButton(onClick = {
                    val time = Calendar.getInstance().apply { timeInMillis = at }
                    TimePickerDialog(context, { _, hour, minute ->
                        time.set(Calendar.HOUR_OF_DAY, hour)
                        time.set(Calendar.MINUTE, minute)
                        time.set(Calendar.SECOND, 0)
                        time.set(Calendar.MILLISECOND, 0)
                        at = time.timeInMillis
                        feedback = ""
                    }, time.get(Calendar.HOUR_OF_DAY), time.get(Calendar.MINUTE), true).show()
                }) { Text("Choose time") }
                if (feedback.isNotBlank()) Text(feedback)
            }
        },
        confirmButton = {
            TextButton(enabled = item != null, onClick = {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED
                ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else schedule()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Close") } },
    )
}
