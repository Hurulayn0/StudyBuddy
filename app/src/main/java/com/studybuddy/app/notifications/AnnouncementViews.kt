package com.studybuddy.app.notifications

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import com.google.firebase.firestore.FieldValue
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
internal fun TeacherAnnouncementComposer(uid: String, onDraftSaved: () -> Unit) {
    val collection = remember(uid) { userDocument(uid).collection("announcements") }
    var title by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf(AnnouncementType.GENERAL) }
    var assigned by remember(uid) { mutableStateOf(emptyList<String>()) }
    var selected by rememberSaveable(uid) { mutableStateOf(arrayListOf<String>()) }
    var choose by rememberSaveable { mutableStateOf(false) }
    DisposableEffect(uid) {
        val listener = userDocument(uid).collection("students").addSnapshotListener { snapshot, _ ->
            assigned = snapshot?.documents?.map { it.id }.orEmpty()
        }
        onDispose { listener.remove() }
    }
    var saving by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("New announcement", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(title, { title = it.take(120) }, Modifier.fillMaxWidth(),
            label = { Text("Title") }, singleLine = true, enabled = !saving)
        OutlinedTextField(body, { body = it.take(2000) }, Modifier.fillMaxWidth(),
            label = { Text("Description") }, minLines = 3, enabled = !saving)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AnnouncementType.entries.forEach { option ->
                FilterChip(
                    selected = type == option,
                    enabled = !saving,
                    onClick = { type = option },
                    label = { Text(if (option == AnnouncementType.GENERAL) "General" else option.label) },
                )
            }
        }
        TextButton(enabled = !saving, onClick = { choose = !choose }) {
            Text(if (choose) "Use all assigned students" else "Select individual students")
        }
        if (choose) assigned.forEach { student ->
            FilterChip(selected = student in selected, enabled = !saving, label = { Text(student) }, onClick = {
                selected = ArrayList(if (student in selected) selected - student else selected + student)
            })
        }
        Button(enabled = !saving && title.isNotBlank() && body.isNotBlank() &&
            (!choose || selected.any { it in assigned }), onClick = {
            saving = true
            feedback = ""
            collection.document().set(mapOf(
                "title" to title.trim(), "body" to body.trim(), "type" to type.wireValue,
                "status" to "draft", "createdAt" to FieldValue.serverTimestamp(),
            ) + if (choose) mapOf("targets" to selected.filter { it in assigned }) else emptyMap()).addOnCompleteListener { task ->
                saving = false
                if (task.isSuccessful) {
                    title = ""
                    body = ""
                    type = AnnouncementType.GENERAL
                    onDraftSaved()
                } else feedback = "Couldn't save the draft."
            }
        }) { Text(if (saving) "Saving…" else "Save draft") }
        if (feedback.isNotBlank()) Text(feedback)
    }
}

@Composable
internal fun TeacherNotificationHistory(uid: String, items: List<Announcement>, loadError: String?) {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var submitting by remember { mutableStateOf(false) }
    var sendError by remember { mutableStateOf(false) }
    val drafts = items.filter { it.status == "draft" }
    val history = items.filter { it.status != "draft" }.sortedByDescending { it.submittedAt }

    loadError?.let { Text(it) }
    if (drafts.isNotEmpty()) {
        Text("Drafts", style = MaterialTheme.typography.titleLarge)
        drafts.forEach { item -> TeacherHistoryCard(item) { selectedId = item.id; sendError = false } }
    }
    Text("Send history", style = MaterialTheme.typography.titleLarge)
    if (history.isEmpty() && loadError == null) Text("No announcements have been submitted yet.")
    history.forEach { item -> TeacherHistoryCard(item) { selectedId = item.id; sendError = false } }

    items.firstOrNull { it.id == selectedId }?.let { item ->
        AlertDialog(
            onDismissRequest = { if (!submitting) selectedId = null },
            title = { Text(item.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(item.body)
                    Text(item.type.label)
                    item.sendDateLabel()?.let { Text(it) }
                    if (item.pushSentAt != null && item.submittedAt != null) {
                        Text("Submitted " + formatDate(item.submittedAt))
                    }
                    Text(item.deliveryLabel())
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
                    }) { Text(if (submitting) "Submitting…" else if (item.retryable) "Retry failed delivery" else "Send to students") }
                }
            },
            dismissButton = {
                TextButton(enabled = !submitting, onClick = { selectedId = null }) { Text("Close") }
            },
        )
    }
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
    pushSentAt != null -> "First push sent " + formatDate(pushSentAt)
    completedAt != null -> "Processed " + formatDate(completedAt)
    submittedAt != null -> "Submitted " + formatDate(submittedAt)
    else -> null
}

private fun Announcement.deliveryLabel(): String = when (status) {
    "draft" -> "Draft"
    "queued" -> "Queued for sending"
    "rejected" -> "Rejected · Check teacher access and student assignments"
    "delivered" -> when {
        recipientCount == 0L -> "No eligible recipients"
        pushAccepted == 0L && pushUnconfirmed > 0L -> "Inbox only · Push unconfirmed"
        pushAccepted == 0L -> "Inbox only · No registered devices"
        pushUnconfirmed > 0L || (recipientsWithPush != null && recipientsWithPush < recipientCount) ->
            "Partially sent · FCM acceptance"
        recipientsWithPush == null -> "Push accepted by FCM"
        else -> "Sent · FCM accepted"
    }
    else -> "Status unavailable"
}

@Composable
internal fun AnnouncementCard(item: Announcement, actions: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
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
        AnnouncementCard(item) {
            TextButton(onClick = {
                userDocument(uid).collection("inbox").document(item.id).update("read", !item.read)
                    .addOnCompleteListener { updateError = !it.isSuccessful }
            }) { Text(if (item.read) "Mark unread" else "Mark read") }
            TextButton(onClick = {
                context.startActivity(Intent(context, PushInboxActivity::class.java)
                    .putExtra("uid", uid).putExtra("announcement_id", item.id))
            }) { Text("Open announcement") }
            TextButton(onClick = { reminderId = item.id }) { Text("Schedule reminder") }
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
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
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
    var at by rememberSaveable { mutableLongStateOf(System.currentTimeMillis() + 10 * 60_000) }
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
