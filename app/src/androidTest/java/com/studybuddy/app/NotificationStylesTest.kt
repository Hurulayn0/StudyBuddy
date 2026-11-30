package com.studybuddy.app

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.core.app.NotificationCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.*
import com.studybuddy.app.school.CourseworkLink
import com.studybuddy.app.school.courseworkProgress
import com.studybuddy.app.school.setCourseworkDone
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.TimeUnit

class NotificationStylesTest {
    private val compose by lazy { createEmptyComposeRule() }
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val mode get() = InstrumentationRegistry.getArguments().getString("notificationStyles")
    private val run get() = InstrumentationRegistry.getArguments().getString("stylesRun") ?: "local"
    private val teacher = "device_teacher"
    private val student = "device_student"
    private val original get() = "Course discussion $run"
    private val firstReply = "Could you confirm which chapter to read?"
    private val followUp = "Please read chapter four before class."
    private val secondReply = "Thanks, I will read chapter four."
    private val assignment get() = "Research outline $run"
    private val exam get() = "Database systems exam $run"
    private val lesson get() = "Database systems $run"
    private val manager get() = context.getSystemService(NotificationManager::class.java)

    @get:Rule val scenarioRule = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS && mode in setOf("teacher", "student")
    }

    @Test fun teacherCreatesCourseworkAndRepliesFromStudentReplies() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS && mode == "teacher")
        signIn("teacher")
        waitText("Teacher Home")
        val queue = userDocument(teacher).collection("announcements")
        val source = queue.document()
        save(source.id, original, "Please review the reading before our next class.", "general")
        click("Notification history")
        waitText("Student replies")
        val replies = userDocument(teacher).collection("announcementReplies").whereEqualTo("announcementId", source.id)
        val initial = awaitValue("student reply for $run", 120_000) {
            get(replies.get(Source.SERVER)).documents.singleOrNull()
        }
        waitText(firstReply)
        assertEquals(student, initial.getString("studentUid"))
        assertNotNull(initial.getDate("createdAt"))
        val followUpTag = "follow-up-${initial.id}"
        compose.waitUntil(20_000) { compose.onAllNodesWithTag(followUpTag).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag(followUpTag).performScrollTo().performClick()
        compose.onNodeWithText("Message").performTextInput(followUp)
        click("Send reply")
        waitText("Reply queued for delivery. Push delivery has not been confirmed.")
        val responses = awaitValue("second student reply for $run", 120_000) {
            get(replies.get(Source.SERVER)).documents.takeIf { it.size == 2 }
        }
        assertEquals(setOf(firstReply, secondReply), responses.map { it.getString("body") }.toSet())
        waitText(secondReply)

        val course = userDocument(teacher).collection("lessons").document()
        val now = System.currentTimeMillis()
        get(course.set(mapOf("name" to lesson, "teacher" to "Local teacher", "room" to "B203",
            "start" to (now + 86_400_000), "end" to (now + 90_000_000), "students" to listOf(student))))
        save(queue.document().id, assignment, "Submit your annotated research outline.", "assignment", course.id)
        save(queue.document().id, exam, "Review the query and indexing exercises.", "exam", course.id,
            scheduled = Date(System.currentTimeMillis() + 20_000))
    }

    @Test fun studentRendersThreeStylesFromDeliveredRecords() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS && mode == "student")
        // Integration reruns can reuse only records actually delivered by a previous teacher run.
        val replay = InstrumentationRegistry.getArguments().getString("replayStyles") == "true"
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        signIn("student")
        AnnouncementNotifications.cancelVisible(context)
        val originalInbox = inbox(original)
        val threadId = originalInbox.id.removePrefix("${teacher}_")
        if (replay) {
            resetReceipt(originalInbox.id)
            val key = "teacher_announcements:$student:conversation:$teacher:$threadId"
            context.getSharedPreferences("announcement_conversation_receipts", 0).edit()
                .remove("$key/time").remove("$key/id").commit()
        }
        // Calls the application's data-message handler with the same data shape as FCM.
        // Firebase is local and this transport is simulated.
        receive(originalInbox.id)
        val regular = awaitNotice(originalInbox.id, Notification.BigTextStyle::class.java)
        assertNull(summary())
        if (!replay) {
            replyFromShade(original, firstReply)
            reply(regular, firstReply)
        }
        regular.contentIntent.send()
        waitText("Conversation")
        waitText(firstReply)
        waitText("Local student (you)")
        assertEquals(1, compose.onAllNodesWithText(firstReply).fetchSemanticsNodes().size)
        assertEquals(1, compose.onAllNodesWithText("Please review the reading before our next class.")
            .fetchSemanticsNodes().size)
        manager.cancel("teacher_announcements:$student:${originalInbox.id}", 9500)
        StudentNotificationGroup.refresh(context, student)

        val conversation = awaitValue("delivered teacher follow-up", 100_000) {
            get(userDocument(student).collection("inbox").whereEqualTo("body", followUp).get(Source.SERVER))
                .documents.firstOrNull { it.getString("threadId") == threadId }
        }
        waitText(followUp)
        assertEquals(1, compose.onAllNodesWithText(followUp).fetchSemanticsNodes().size)
        receive(conversation.id, conversation = true)
        val thread = awaitValue("MessagingStyle") {
            manager.activeNotifications.singleOrNull {
                it.notification.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.MessagingStyle::class.java.name
            }
        }
        val style = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(thread.notification)!!
        assertEquals("Local student", style.user.name.toString())
        val initialMessages = listOf(originalInbox.getString("body"), firstReply, followUp)
        val initialSenders = listOf("Local teacher", "Local student", "Local teacher")
        assertEquals(if (replay) initialMessages + secondReply else initialMessages, style.messages.map { it.text.toString() })
        assertEquals(if (replay) initialSenders + "Local student" else initialSenders, style.messages.map { it.person?.name.toString() })
        assertEquals(originalInbox.getDate("sentAt")!!.time, style.messages.first().timestamp)
        assertEquals(conversation.getDate("sentAt")!!.time, style.messages[2].timestamp)
        assertTrue(style.messages.zipWithNext().all { (a, b) -> a.timestamp <= b.timestamp })
        receive(conversation.id, conversation = true)
        captureExpanded(followUp, firstReply, "messaging-style")
        thread.notification.contentIntent.send()
        waitText("Conversation")
        waitText(firstReply)
        StudySessionService.request(context, "start")
        awaitValue("study timer") { manager.activeNotifications.singleOrNull { it.id == 8100 } }
        if (!replay) reply(thread.notification, secondReply)
        waitText(secondReply)
        assertEquals(1, compose.onAllNodesWithText(secondReply).fetchSemanticsNodes().size)

        try {
            // The real original announcement is still a separate event from the conversation.
            resetReceipt(originalInbox.id)
            receive(originalInbox.id)
            val restored = awaitNotice(originalInbox.id, Notification.BigTextStyle::class.java)
            val rootTag = "teacher_announcements:$student:${originalInbox.id}"
            val work = inbox(assignment)
            if (replay) resetReceipt(work.id)
            receive(work.id)
            val assignmentNotice = awaitNotice(work.id, Notification.DecoratedCustomViewStyle::class.java)
            awaitValue("two notifications grouped") { summary()?.takeIf { it.number == 2 } }
            val scheduledExam = inbox(exam)
            val task = CourseworkLink(teacher, scheduledExam.getString("linkId")!!)
            if (replay) {
                resetReceipt(scheduledExam.id)
                get(setCourseworkDone(student, task, false))
            }
            receive(scheduledExam.id)
            val examNotice = awaitNotice(scheduledExam.id, Notification.DecoratedCustomViewStyle::class.java)
            assertEquals(assignment, assignmentNotice.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertEquals(exam, examNotice.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            val assignmentLink = CourseworkLink(teacher, work.getString("linkId")!!)
            assertCourseworkLayout(assignmentNotice, assignmentLink, assignment, "Assignment", "Submit your annotated research outline.")
            assertCourseworkLayout(examNotice, task, exam, "Exam", "Review the query and indexing exercises.")
            val remaining = awaitValue("three notifications grouped") { summary()?.takeIf { it.number == 3 } }
            assertEquals(Notification.InboxStyle::class.java.name, remaining.extras.getString(Notification.EXTRA_TEMPLATE))
            assertEquals("StudyBuddy", remaining.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
            assertEquals("3 New Notifications", remaining.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            awaitValue("three Android child records in the same group") {
                manager.activeNotifications.filter {
                    it.notification.group == remaining.group && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
                }.takeIf { it.size == 3 }
            }
            val lines = remaining.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map(CharSequence::toString)
            assertEquals(3, lines.size)
            assertEquals(setOf(assignment, exam, original), lines.toSet())
            // Allow the last heads-up card to return to the group before capturing SystemUI.
            SystemClock.sleep(5000)
            openShade()
            try { screenshot("inbox-style-three") } finally { shell("cmd statusbar collapse") }
            remaining.contentIntent.send()
            waitText("Teacher announcements")
            click("Tasks")
            waitText(assignment)
            waitText(exam)

            examNotice.actions.single { it.title == "Mark as Done" }.actionIntent.send()
            awaitValue("exam completed and removed") {
                get(courseworkProgress(student, teacher).document(task.id).get(Source.SERVER))
                    .takeIf { it.getBoolean("done") == true && manager.activeNotifications.none { n -> n.tag?.endsWith(scheduledExam.id) == true } }
            }
            awaitValue("summary updated after completion") { summary()?.takeIf { it.number == 2 } }
            manager.cancel(rootTag, 9500)
            restored.deleteIntent.send()
            val lone = awaitValue("lone assignment survives summary removal") {
                manager.activeNotifications.singleOrNull { it.tag?.endsWith(work.id) == true && it.notification.group == null }
                    ?.takeIf { summary() == null }
            }
            assertCourseworkLayout(lone.notification, assignmentLink, assignment, "Assignment", "Submit your annotated research outline.")
            timerAction("Pause").actionIntent.send()
            timerAction("Resume").actionIntent.send()
            timerAction("Pause")
            shell("appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
            val remind = lone.notification.actions.single { it.title == "Remind Me" }.actionIntent
            assertTrue(remind.isActivity)
            remind.send()
            waitText("Announcement reminder")
            waitText(assignment)
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, student, assignmentLink.reminderId))
            screenshot("coursework-reminder")
            click("Save")
            waitText("Cancel scheduled reminder")
            awaitValue("assignment reminder scheduled") {
                AnnouncementNotifications.scheduledAt(context, student, assignmentLink.reminderId)
                    .takeIf { it > System.currentTimeMillis() }
            }
            click("Cancel scheduled reminder")
            waitText("Reminder cancelled.")
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, student, assignmentLink.reminderId))
            assignmentNotice.contentIntent.send()
            waitText(assignment)
            waitText("Submit your annotated research outline.")
            timerAction("Finish").actionIntent.send()
            awaitValue("study timer finished") {
                Unit.takeIf { manager.activeNotifications.none { it.id == 8100 } }
            }
        } finally {
            StudySessionService.request(context, "finish")
            AnnouncementNotifications.cancelVisible(context)
        }
    }

    @Test fun studentTestsReminderFromTheExpandedPanel() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS && mode == "student" &&
            InstrumentationRegistry.getArguments().getString("standalonePanel") == "true")
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        signIn("student")
        shell("appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
        AnnouncementNotifications.cancelVisible(context)
        val work = inbox(assignment)
        val link = CourseworkLink(teacher, work.getString("linkId")!!)
        AnnouncementNotifications.cancelReminder(context, student, link.reminderId)
        resetReceipt(work.id)
        receive(work.id)
        val notice = awaitNotice(work.id, Notification.DecoratedCustomViewStyle::class.java)
        assertTrue(notice.actions.single { it.title == "Remind Me" }.actionIntent.isActivity)
        try {
            openShade()
            fun visibleReminderAction() = findNode {
                it.isVisibleToUser && it.text?.toString().equals("Remind Me", ignoreCase = true)
            }
            if (visibleReminderAction() == null) expandRow(findRow(assignment))
            val button = awaitValue("coursework action in the expanded panel", check = ::visibleReminderAction)
            screenshot("coursework-expanded")
            tap(button)
            waitText("Announcement reminder")
            waitText(assignment)
            screenshot("coursework-reminder")
            click("Save")
            waitText("Cancel scheduled reminder")
            assertTrue(AnnouncementNotifications.scheduledAt(context, student, link.reminderId) > System.currentTimeMillis())
            click("Cancel scheduled reminder")
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, student, link.reminderId))
        } finally {
            shell("cmd statusbar collapse")
            AnnouncementNotifications.cancelReminder(context, student, link.reminderId)
            AnnouncementNotifications.cancelVisible(context)
        }
    }

    private fun save(id: String, title: String, body: String, type: String, course: String? = null, scheduled: Date? = null) =
        get(saveAnnouncementSubmission(teacher, id, title, body, type, listOf(student),
            if (course == null) null else "lesson", course, Date(System.currentTimeMillis() + 172_800_000), true, scheduled, null))

    private fun signIn(role: String) {
        check(FirebaseConnection.initialize(context))
        get(FirebaseConnection.auth().signInWithEmailAndPassword("$role-device@example.test", "DeviceTest123!"))
        shell("am start -W -n ${context.packageName}/.MainActivity")
    }

    private fun inbox(title: String) = awaitValue("delivered $title", 100_000) {
        get(userDocument(student).collection("inbox").whereEqualTo("title", title).get(Source.SERVER))
            .documents.singleOrNull { it.getString("threadId") == null }
    }

    private fun receive(id: String, conversation: Boolean = false) = receiveTeacherAnnouncement(
        context, mapOf("type" to "teacher_announcement", "recipientUid" to student,
            "announcementId" to id, "conversation" to conversation.toString()),
    )

    private fun resetReceipt(id: String) {
        context.getSharedPreferences("announcement_push_receipts", 0).edit().remove("$student/$id").commit()
    }

    private fun awaitNotice(id: String, style: Class<*>) = awaitValue(style.simpleName) {
        manager.activeNotifications.singleOrNull { it.tag == "teacher_announcements:$student:$id" }
            ?.notification?.takeIf {
                it.extras.getString(Notification.EXTRA_TEMPLATE) == style.name &&
                    it.extras.getString(StudentNotificationGroup.CHILD) == student
            }
    }

    private fun summary() = manager.activeNotifications.firstOrNull {
        StudentNotificationGroup.isSummary(it.id, it.tag)
    }?.notification

    private fun timerAction(label: String) = awaitValue("timer $label action") {
        manager.activeNotifications.singleOrNull { it.id == 8100 }?.notification?.actions
            ?.singleOrNull { it.title == label }
    }

    @Suppress("DEPRECATION")
    private fun assertCourseworkLayout(notice: Notification, link: CourseworkLink, title: String, label: String, body: String) {
        val due = get(userDocument(teacher).collection("coursework").document(link.id).get(Source.SERVER)).getDate("due")!!
        val formatted = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(due)
        assertTrue(notice.extras.getCharSequence(Notification.EXTRA_TEXT).toString().contains(body))
        instrumentation.runOnMainSync {
            val layout = checkNotNull(notice.bigContentView).apply(context, FrameLayout(context))
            assertEquals(label, layout.findViewById<TextView>(R.id.coursework_notification_type).text.toString())
            assertEquals(title, layout.findViewById<TextView>(R.id.coursework_notification_title).text.toString())
            assertEquals(body, layout.findViewById<TextView>(R.id.coursework_notification_body).text.toString())
            val details = layout.findViewById<TextView>(R.id.coursework_notification_details).text.toString()
            assertTrue(details.contains(lesson) && details.contains(formatted))
        }
    }

    private fun reply(notification: Notification, body: String) {
        val action = notification.actions.single { it.title == "Reply" }
        val inputs = action.remoteInputs
        val intent = Intent()
        RemoteInput.addResultsToIntent(inputs, intent, Bundle().apply { putCharSequence(inputs.single().resultKey, body) })
        action.actionIntent.send(context, 0, intent)
    }

    private fun replyFromShade(title: String, body: String) {
        openShade()
        try {
            val row = findRow(title)
            if (findIn(row) { it.text?.toString() == "Reply" && it.isVisibleToUser } == null) {
                expansionToggle(row)?.let(::tap)
            }
            val action = awaitValue("Reply in SystemUI") { findNode { it.text?.toString() == "Reply" } }
            tap(action)
            val editor = awaitValue("inline reply editor") {
                findNode { it.viewIdResourceName?.endsWith(":id/remote_input_text") == true }
            }
            assertTrue(editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, body)
            }))
            tap(awaitValue("inline reply send") { findNode { it.viewIdResourceName?.endsWith(":id/remote_input_send") == true } })
        } finally {
            shell("cmd statusbar collapse")
        }
    }

    private fun captureExpanded(title: String, expandedText: String, name: String) {
        openShade()
        try {
            val row = findRow(title)
            if (findNode { it.text?.toString()?.contains(expandedText) == true && it.isVisibleToUser } == null) {
                expandRow(row)
            }
            try {
                awaitValue("expanded $expandedText") { findNode { it.text?.toString()?.contains(expandedText) == true && it.isVisibleToUser } }
            } catch (failure: IllegalStateException) {
                screenshot("$name-diagnostic")
                throw failure
            }
            screenshot(name)
        } finally {
            shell("cmd statusbar collapse")
        }
    }

    private fun screenshot(name: String) {
        val file = File(checkNotNull(context.getExternalFilesDir("verification")), "$name.png")
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }

    private fun findRow(title: String) = awaitValue("SystemUI row for $title") {
        val node = findNode { it.text?.toString()?.contains(title) == true && it.isVisibleToUser }
        generateSequence(node) { it.parent }.firstOrNull {
            it.viewIdResourceName == "com.android.systemui:id/expandableNotificationRow"
        }
    }

    private fun expansionToggle(row: AccessibilityNodeInfo) =
        findIn(row) {
            it.isVisibleToUser && (it.contentDescription?.toString()?.startsWith("Expand") == true ||
                it.viewIdResourceName?.endsWith(":id/expand_button") == true)
        }

    private fun expandRow(row: AccessibilityNodeInfo) {
        if (row.performAction(AccessibilityNodeInfo.ACTION_EXPAND)) return
        val toggle = expansionToggle(row)
        if (toggle != null) {
            tap(toggle)
        } else {
            val bounds = Rect().also(row::getBoundsInScreen)
            val density = context.resources.displayMetrics.density
            shell("input tap ${bounds.right - (28 * density).toInt()} ${bounds.top + (40 * density).toInt()}")
        }
    }

    private fun openShade() {
        fun visible() = findNode { node ->
            node.isVisibleToUser && node.packageName?.toString() == "com.android.systemui" &&
                node.viewIdResourceName?.endsWith(":id/expandableNotificationRow") == true
        } != null
        shell("cmd statusbar expand-notifications")
        val settle = SystemClock.elapsedRealtime() + 1800
        while (!visible() && SystemClock.elapsedRealtime() < settle) SystemClock.sleep(100)
        if (!visible()) {
            val middle = context.resources.displayMetrics.widthPixels / 2
            val bottom = context.resources.displayMetrics.heightPixels / 2
            shell("input swipe $middle 5 $middle $bottom 350")
        }
        awaitValue("visible Android notification panel") { Unit.takeIf { visible() } }
        SystemClock.sleep(350)
    }

    private fun tap(node: AccessibilityNodeInfo) {
        check(generateSequence(node) { it.parent }.any { it.isClickable && it.performAction(AccessibilityNodeInfo.ACTION_CLICK) })
    }

    private fun findNode(test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val automation = instrumentation.uiAutomation
        val roots = listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root }
        return roots.firstNotNullOfOrNull { findIn(it, test) }
    }

    private fun findIn(node: AccessibilityNodeInfo, test: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (test(node)) return node
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { findIn(it, test)?.let { match -> return match } }
        }
        return null
    }

    private fun shell(command: String) =
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }

    private fun click(text: String) {
        val node = compose.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }

    private fun waitText(text: String, timeout: Long = 30_000) =
        compose.waitUntil(timeout) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun <T> get(task: com.google.android.gms.tasks.Task<T>): T = Tasks.await(task, 15, TimeUnit.SECONDS)

    private fun <T : Any> awaitValue(label: String, timeout: Long = 30_000, check: () -> T?): T {
        val end = SystemClock.elapsedRealtime() + timeout
        do {
            check()?.let { return it }
            SystemClock.sleep(200)
        } while (SystemClock.elapsedRealtime() < end)
        error("Timed out waiting for $label")
    }
}
