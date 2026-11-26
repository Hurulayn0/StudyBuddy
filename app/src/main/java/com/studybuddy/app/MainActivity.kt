package com.studybuddy.app

import android.os.Bundle
import android.Manifest
import android.app.Notification
import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import java.util.Calendar
import java.text.SimpleDateFormat
import java.util.Locale
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.google.firebase.auth.FirebaseAuth
import com.studybuddy.app.notifications.Announcement
import com.studybuddy.app.notifications.DeviceRegistration
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.StudentAnnouncements
import com.studybuddy.app.notifications.TeacherAnnouncementComposer
import com.studybuddy.app.notifications.TeacherNotificationHistory
import com.studybuddy.app.notifications.rememberAnnouncements
import androidx.compose.runtime.LaunchedEffect
import com.studybuddy.app.ui.theme.StudyBuddyTheme

private val Purple = Color(0xFF6754A7)
private val Dark = Color(0xFF392D57)
private val Lavender = Color(0xFFE9DFFF)
private val Pink = Color(0xFFFFDCEB)
private val Paper = Color(0xFFFFFBFF)
private val Soft = Color(0xFFF6F0FF)

private data class Notice(val title: String, val message: String, val kind: String)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.studybuddy.app.school.SchoolSchedule.reconcile(this)
        setContent { StudyBuddyTheme { StudyBuddyApp() } }
    }
}

@Composable
private fun StudyBuddyApp() {
    val context = LocalContext.current
    val auth = remember(context) {
        if (FirebaseConnection.initialize(context)) FirebaseConnection.auth() else null
    }
    val session = rememberAccountSession(auth)
    var selectedRole by rememberSaveable { mutableStateOf<AccountRole?>(null) }
    var logoutError by remember { mutableStateOf(false) }
    fun signOut() {
        logoutError = false
        if (auth != null) DeviceRegistration.signOut(context, auth, onPending = { logoutError = true }) { success ->
            logoutError = !success
            if (success) selectedRole = null
        }
    }

    val uid = session.user?.uid
    if (uid != null && session.role != null) com.studybuddy.app.school.LessonSync(uid, session.role == AccountRole.TEACHER)
    LaunchedEffect(uid, session.role) {
        if (!BuildConfig.USE_FIREBASE_EMULATORS && uid != null && session.role != null) {
            DeviceRegistration.refresh(context.applicationContext, uid)
        }
    }
    when {
        uid == null -> AccountLogin(auth) { selectedRole = it }
        session.role == null || (selectedRole != null && session.role != selectedRole) -> {
            Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.Center) {
                Text(if (session.role == null) session.message else "This account does not match the selected sign-in type.")
                TextButton(onClick = ::signOut) { Text("Back to sign in") }
            }
        }
        session.role == AccountRole.TEACHER -> key(uid) {
            AdminPage(uid, onSignOut = ::signOut)
        }
        else -> key(uid) {
            StudentApp(uid, session.user?.email.orEmpty().substringBefore('@'), onSignOut = ::signOut)
        }
    }

    if (logoutError) AlertDialog(
        onDismissRequest = { logoutError = false },
        title = { Text("Sign-out pending") },
        text = { Text("Connect to the internet to remove this device's notification registration.") },
        confirmButton = { TextButton(onClick = { logoutError = false }) { Text("Close") } },
    )
}

@Composable
private fun StudentApp(uid: String, studentName: String, onSignOut: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf("Home") }
    val context = LocalContext.current
    val tasks = remember { mutableStateListOf<StudyTask>().apply { addAll(TaskStore.load(context)) } }
    DisposableEffect(context) {
        val prefs = TaskStore.preferences(context)
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == "tasks") {
                tasks.clear()
                tasks.addAll(TaskStore.load(context))
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val (announcements, announcementError) = rememberAnnouncements(uid)
    val notices = announcements.map { Notice(it.title, it.body, "Teacher announcement") }

    Box(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFFFFF0F7), Color(0xFFF3EDFF), Color(0xFFEAF8FF)))
        )
    ) {
        Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
            TextButton(onClick = onSignOut, modifier = Modifier.align(Alignment.End)) { Text("Sign out") }
            Column(modifier = Modifier.weight(1f)) {
                when (screen) {
                    "Home" -> HomePage(studentName, tasks, notices, onAdd = { screen = "Tasks" }, onNotifications = { screen = "Notifications" })
                    "Tasks" -> TasksPage(uid, tasks, onAdd = { name, course ->
                        val id = TaskStore.preferences(context).getInt("next_id", 4).coerceAtLeast((tasks.maxOfOrNull { it.id } ?: 0) + 1)
                        TaskStore.preferences(context).edit().putInt("next_id", id + 1).commit()
                        TaskStore.save(context, tasks + StudyTask(id, name, course))
                    }, onToggle = { id, checked ->
                        TaskStore.save(context, tasks.map { if (it.id == id) it.copy(done = checked) else it })
                        if (checked) com.studybuddy.app.notifications.TaskNotifications.cancel(context, id)
                    }, onDelete = { id ->
                        TaskStore.save(context, tasks.filterNot { it.id == id })
                        com.studybuddy.app.notifications.TaskNotifications.cancel(context, id)
                    })
                    "Notifications" -> NotificationsPage(uid, announcements, announcementError, tasks, onAddTask = { screen = "Tasks" })
                }
            }
            StudyNavigation(screen, listOf("Home", "Tasks", "Notifications")) { screen = it }
        }
    }
}

@Composable
private fun AccountLogin(auth: FirebaseAuth?, onRoleSelected: (AccountRole) -> Unit) {
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun signIn(role: AccountRole) {
        if (auth == null) return
        onRoleSelected(role)
        busy = true
        error = ""
        auth.signInWithEmailAndPassword(email.trim(), password).addOnCompleteListener { result ->
            busy = false
            if (!result.isSuccessful) error = "Sign-in failed. Check your email, password, and connection."
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("✦", fontSize = 76.sp, color = Purple)
        Text("StudyBuddy", fontSize = 35.sp, fontWeight = FontWeight.Bold, color = Dark)
        Spacer(Modifier.height(10.dp))
        Spacer(Modifier.height(30.dp))
        PrettyCard {
            Text("Sign in to your account", fontSize = 23.sp, fontWeight = FontWeight.SemiBold, color = Dark)
            OutlinedTextField(
                value = email,
                onValueChange = { email = it },
                label = { Text("Email") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                enabled = !busy,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(15.dp)
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Password") },
                enabled = !busy,
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation()
            )
            Spacer(Modifier.height(18.dp))
            val canSignIn = auth != null && !busy && email.isNotBlank() && password.isNotBlank()
            Button(
                onClick = { signIn(AccountRole.STUDENT) },
                enabled = canSignIn,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Purple)
            ) { Text("Student sign-in") }
            OutlinedButton(
                onClick = { signIn(AccountRole.TEACHER) },
                enabled = canSignIn,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Teacher sign-in") }
            if (busy) Text("Signing in…")
            if (auth == null) Text("Firebase setup is missing.")
            if (error.isNotBlank()) Text(error, color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun PageTitle(title: String, subtitle: String) {
    Column(Modifier.padding(bottom = 20.dp)) {
        Text(title, fontSize = 29.sp, fontWeight = FontWeight.Bold, color = Dark)
        Spacer(Modifier.height(5.dp))
        Text(subtitle, color = Purple, fontSize = 14.sp)
    }
}

@Composable
private fun PrettyCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Paper),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        content = { Column(Modifier.padding(18.dp), content = content) }
    )
}

@Composable
private fun HomePage(name: String, tasks: List<StudyTask>, notices: List<Notice>, onAdd: () -> Unit, onNotifications: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Spacer(Modifier.height(16.dp))
        PageTitle("Hello, ${name.ifBlank { "student" }}! ✨", "Let's make today productive.")
        Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = Lavender)) {
            Column(Modifier.fillMaxWidth().padding(20.dp)) {
                Text("Your study overview", fontWeight = FontWeight.Bold, fontSize = 19.sp, color = Dark)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${tasks.count { !it.done }}", fontSize = 30.sp, color = Purple, fontWeight = FontWeight.Bold)
                        Text("To do", fontSize = 13.sp)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("${tasks.count { it.done }}", fontSize = 30.sp, color = Purple, fontWeight = FontWeight.Bold)
                        Text("Completed", fontSize = 13.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Upcoming tasks", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Dark)
            TextButton(onClick = onAdd) { Text("+ Add task") }
        }
        PrettyCard {
            if (tasks.none { !it.done }) Text("All done — amazing work!", color = Purple)
            tasks.filter { !it.done }.take(3).forEachIndexed { index, task ->
                Text("•  ${task.name}", color = Dark, fontSize = 15.sp)
                Text("    ${task.course}", fontSize = 12.sp, color = Color.Gray)
                if (index < 2) Spacer(Modifier.height(14.dp))
            }
        }
        Spacer(Modifier.height(22.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Latest updates", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Dark)
            TextButton(onClick = onNotifications) { Text("View all") }
        }
        PrettyCard {
            notices.take(2).forEach { notice ->
                Text("✦  ${notice.title}", fontWeight = FontWeight.SemiBold, color = Dark)
                Text(notice.message, fontSize = 13.sp, color = Color.Gray)
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

@Composable
private fun TasksPage(uid: String, tasks: List<StudyTask>, onAdd: (String, String) -> Unit, onToggle: (Int, Boolean) -> Unit, onDelete: (Int) -> Unit) {
    var dialog by remember { mutableStateOf(false) }
    var taskName by remember { mutableStateOf("") }
    var course by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Spacer(Modifier.height(16.dp))
        PageTitle("My Tasks 📚", "Manage your homework and deadlines.")
        Button(onClick = { dialog = true }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple), shape = RoundedCornerShape(14.dp)) {
            Text("+  Add New Task")
        }
        Spacer(Modifier.height(17.dp))
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { com.studybuddy.app.school.StudentCoursework(uid) }
            items(tasks, key = { it.id }) { task ->
                PrettyCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = task.done, onCheckedChange = { onToggle(task.id, it) })
                        Column(Modifier.weight(1f)) {
                            Text(task.name, fontWeight = FontWeight.SemiBold, color = Dark, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(task.course.ifBlank { "General" }, fontSize = 12.sp, color = Purple)
                        }
                        TextButton(onClick = { onDelete(task.id) }) { Text("Delete") }
                    }
                }
            }
        }
    }
    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("New Task") },
            text = {
                Column {
                    OutlinedTextField(taskName, { taskName = it }, label = { Text("Task title") }, singleLine = true)
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(course, { course = it }, label = { Text("Course") }, singleLine = true)
                }
            },
            confirmButton = { TextButton(enabled = taskName.isNotBlank(), onClick = {
                onAdd(taskName.trim(), course.trim())
                taskName = ""; course = ""; dialog = false
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Cancel") } }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NotificationsPage(uid: String, announcements: List<Announcement>, announcementError: String?, tasks: List<StudyTask>, onAddTask: () -> Unit) {
    var showReminder by remember { mutableStateOf(false) }
    var reminderTaskId by remember { mutableStateOf<Int?>(null) }
    val schoolContext = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Spacer(Modifier.height(16.dp))
        PageTitle("Notifications", "Your reminders and announcements in one place.")
        Card(shape = RoundedCornerShape(22.dp), colors = CardDefaults.cardColors(containerColor = Lavender)) {
            Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("My lessons", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Dark)
                Text("Keep track of your lesson times and current classes.", color = Purple)
                Button(onClick = { schoolContext.startActivity(Intent(schoolContext, com.studybuddy.app.school.SchoolLessonsActivity::class.java)) }, modifier = Modifier.fillMaxWidth()) { Text("View lessons") }
            }
        }
        Spacer(Modifier.height(14.dp))
        StudentAnnouncements(uid, announcements, announcementError)
        Spacer(Modifier.height(12.dp))
        com.studybuddy.app.notifications.NotificationDemoCard(
            tasks = tasks, onAddTask = onAddTask,
            onPlanReminder = { id -> reminderTaskId = id; showReminder = true }
        )
        if (showReminder) {
            AlertDialog(
                onDismissRequest = { showReminder = false },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        TaskReminderCard(tasks, reminderTaskId)
                    }
                },
                confirmButton = { TextButton(onClick = { showReminder = false }) { Text("Close") } },
            )
        }
    }
}

// The user chooses a real task from the Tasks screen before testing the local notification.
@Composable
private fun TaskReminderCard(tasks: List<StudyTask>, initialTaskId: Int? = null) {
    val context = LocalContext.current
    val activeTasks = tasks.filterNot { it.done }
    var selectedTaskId by remember { mutableStateOf(initialTaskId ?: activeTasks.firstOrNull()?.id) }
    var expanded by remember { mutableStateOf(false) }
    val selectedTask = activeTasks.firstOrNull { it.id == selectedTaskId }
    val savedTime = selectedTask?.let { TaskStore.preferences(context).getLong("alarm_${it.id}", 0) } ?: 0L
    var chosenTime by remember(selectedTaskId) {
        mutableLongStateOf(savedTime.takeIf { it > 0 } ?: (System.currentTimeMillis() + 600_000L))
    }
    val formattedTime = remember(chosenTime) {
        SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(chosenTime)
    }
    var pendingSchedule by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf("") }

    fun trySchedule() {
        val task = selectedTask ?: return
        if (!com.studybuddy.app.notifications.DemoNotifications.enabled(context, "studybuddy_reminders")) {
            feedback = "Enable assignment notifications in Settings."
            return
        }
        if (chosenTime <= System.currentTimeMillis()) {
            Toast.makeText(context, "Choose a future date and time.", Toast.LENGTH_SHORT).show()
            return
        }
        val result = scheduleTaskNotification(context, task, chosenTime)
        feedback = if (result) "${task.name}\nScheduled for $formattedTime." else "Allow exact alarms, then tap Save reminder again."
        Toast.makeText(
            context,
            if (result) "Reminder scheduled for $formattedTime"
            else "Allow exact alarms and save again.",
            Toast.LENGTH_LONG
        ).show()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted && pendingSchedule) trySchedule()
        else if (!granted) Toast.makeText(context, "Allow notifications in Settings.", Toast.LENGTH_LONG).show()
        pendingSchedule = false
    }

    PrettyCard {
        Text("Schedule reminder", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Dark)
        Spacer(Modifier.height(8.dp))
        Text("Choose an assignment and a reminder time.", color = Color.Gray, fontSize = 13.sp)
        Spacer(Modifier.height(10.dp))
        Box {
            OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
                Text(selectedTask?.let { "${it.name} · ${it.course}" } ?: "Choose an assignment")
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                activeTasks.forEach { task ->
                    DropdownMenuItem(
                        text = { Text("${task.name} · ${task.course}") },
                        onClick = { selectedTaskId = task.id; expanded = false }
                    )
                }
            }
        }
        if (activeTasks.isEmpty()) {
            Text("Add an assignment in Tasks first.", color = Purple, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Text("Reminder: $formattedTime", color = Dark)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val c = Calendar.getInstance().apply { timeInMillis = chosenTime }
                DatePickerDialog(context, { _, year, month, day ->
                    val selected = Calendar.getInstance().apply { timeInMillis = chosenTime }
                    selected.set(Calendar.YEAR, year)
                    selected.set(Calendar.MONTH, month)
                    selected.set(Calendar.DAY_OF_MONTH, day)
                    chosenTime = selected.timeInMillis
                }, c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH)).show()
            }
        ) { Text("Choose date") }
        OutlinedButton(
            modifier = Modifier.fillMaxWidth(),
            onClick = {
                val c = Calendar.getInstance().apply { timeInMillis = chosenTime }
                TimePickerDialog(context, { _, hour, minute ->
                    val selected = Calendar.getInstance().apply { timeInMillis = chosenTime }
                    selected.set(Calendar.HOUR_OF_DAY, hour)
                    selected.set(Calendar.MINUTE, minute)
                    selected.set(Calendar.SECOND, 0)
                    selected.set(Calendar.MILLISECOND, 0)
                    chosenTime = selected.timeInMillis
                }, c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), true).show()
            }
        ) { Text("Choose time") }
        Spacer(Modifier.height(12.dp))
        Button(
            enabled = selectedTask != null && chosenTime > System.currentTimeMillis(),
            onClick = {
                if (Build.VERSION.SDK_INT >= 33 &&
                    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    pendingSchedule = true
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else trySchedule()
            },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.buttonColors(containerColor = Purple),
            shape = RoundedCornerShape(15.dp)
        ) { Text("Save reminder") }
        if (selectedTask != null) TextButton(onClick = {
            com.studybuddy.app.notifications.TaskNotifications.cancel(context, selectedTask.id)
            feedback = "Reminder canceled."
        }) { Text("Cancel task reminder") }
        if (feedback.isNotBlank()) Text(feedback, color = Purple, modifier = Modifier.padding(top = 12.dp))
        Spacer(Modifier.height(8.dp))
        Text(
            "If prompted, allow exact alarms and save again.",
            color = Color.Gray, fontSize = 11.sp
        )
    }
}

@Composable
private fun AdminPage(uid: String, onSignOut: () -> Unit) {
    val context = LocalContext.current
    val (announcements, loadError) = rememberAnnouncements(uid, teacher = true)
    var screen by rememberSaveable { mutableStateOf("Home") }
    val screenState = rememberSaveableStateHolder()

    Column(Modifier.fillMaxSize().statusBarsPadding().background(
        Brush.verticalGradient(listOf(Color(0xFFFFF0F7), Color(0xFFF3EDFF), Color(0xFFEAF8FF)))
    )) {
        TextButton(onClick = onSignOut, modifier = Modifier.align(Alignment.End)) { Text("Sign out") }
        Box(Modifier.weight(1f)) {
            screenState.SaveableStateProvider(screen) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (screen == "Home") {
                        PageTitle("Teacher Home", "Manage lessons and create announcements.")
                        Button(onClick = {
                            context.startActivity(Intent(context, com.studybuddy.app.school.SchoolLessonsActivity::class.java)
                                .putExtra("teacher_mode", true))
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Purple)) {
                            Text("Manage lessons")
                        }
                        PrettyCard {
                            TeacherAnnouncementComposer(uid) {
                                screenState.removeState("Home")
                                if (screen == "Home") screen = "Notifications"
                            }
                        }
                    } else {
                        PageTitle("Notifications", "Open drafts and review your send history.")
                        TeacherNotificationHistory(uid, announcements, loadError)
                    }
                }
            }
        }
        StudyNavigation(screen, listOf("Home", "Notifications")) { screen = it }
    }
}

@Composable
private fun StudyNavigation(screen: String, destinations: List<String>, navigate: (String) -> Unit) {
    NavigationBar(containerColor = Paper, tonalElevation = 0.dp) {
        destinations.forEach { label ->
            val symbol = when (label) {
                "Home" -> "⌂"
                "Tasks" -> "✓"
                else -> "♧"
            }
            NavigationBarItem(
                selected = screen == label,
                onClick = { navigate(label) },
                icon = { Text(symbol, fontSize = 22.sp) },
                label = { Text(label, fontSize = 10.sp) },
                colors = NavigationBarItemDefaults.colors(
                    indicatorColor = Lavender, selectedIconColor = Purple, selectedTextColor = Purple,
                ),
            )
        }
    }
}

private fun scheduleTaskNotification(context: Context, task: StudyTask, whenMillis: Long): Boolean {
    val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

    if (whenMillis <= System.currentTimeMillis()) return false

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        !alarmManager.canScheduleExactAlarms()
    ) {
        context.startActivity(
            Intent(
                android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                android.net.Uri.parse("package:${context.packageName}")
            )
        )
        return false
    }

    return try {
        com.studybuddy.app.notifications.TaskNotifications.schedule(context, task.id, whenMillis, true)
        true
    } catch (_: SecurityException) { false }
}

// This is a LOCAL Android notification demo, not a remote FCM push message.
private fun showTaskReminderNotification(context: Context, task: StudyTask) {
    com.studybuddy.app.notifications.TaskNotifications.show(context, task)
}
