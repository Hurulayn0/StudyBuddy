package com.studybuddy.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.ACADEMIC_REMIND
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.userDocument
import com.studybuddy.app.school.CourseworkLink
import com.studybuddy.app.school.courseworkProgress
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class AcademicNotificationTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenario = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS && InstrumentationRegistry.getArguments().getString("academicNotifications") == "true"
    }

    private val student = "device_student"
    private val teacher = "device_teacher"
    private val assignment = "academicPictureAssignment"
    private val assignmentInbox = "${teacher}_$assignment"
    private val examInbox = "${teacher}_academicInvalidImageExam"
    private val assignmentTitle = "Academic assignment notification"
    private val examTitle = "Academic exam notification"

    @Test fun postsImageAndTextFallbackAndProcessesRealAndroidActions() {
        signIn(student)
        val manager = context.getSystemService(NotificationManager::class.java)
        val link = CourseworkLink(teacher, assignment)
        val completion = courseworkProgress(student, teacher).document(assignment)
        val requestId = UUID.nameUUIDFromBytes("$student/$assignmentInbox/android-reply".toByteArray())
        val reply = userDocument(teacher).collection("announcementReplies").document("$student~$assignment~$requestId")
        val replyText = "Received from the Android notification"
        try {
            val assignmentNotification = postAndWait(manager, assignmentInbox, assignmentTitle)
            assertTrue(assignmentNotification.extras.getString(Notification.EXTRA_TEMPLATE).orEmpty().contains("BigPictureStyle"))
            assertTrue(assignmentNotification.extras.containsKey("android.picture") || assignmentNotification.extras.containsKey("android.pictureIcon"))
            assertEquals("Local academic notification", assignmentNotification.extras.getCharSequence(Notification.EXTRA_TEXT).toString())
            val channel = manager.getNotificationChannel(assignmentNotification.channelId)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
            assertNotNull(channel.sound)
            AnnouncementNotifications.receive(context, student, assignmentInbox)
            assertEquals(1, manager.activeNotifications.count { it.tag == "teacher_announcements:$student:$assignmentInbox" })

            val examNotification = postAndWait(manager, examInbox, examTitle)
            assertTrue(examNotification.extras.getString(Notification.EXTRA_TEMPLATE).orEmpty().contains("BigTextStyle"))
            assertTrue(examNotification.actions.any { it.title.toString() == "Mark as Done" })

            instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME").close()
            val replyAction = assignmentNotification.actions.single { it.title.toString() == "Reply" }
            val inputs = checkNotNull(replyAction.remoteInputs)
            val intent = Intent()
            RemoteInput.addResultsToIntent(inputs, intent, Bundle().apply { putCharSequence(inputs.single().resultKey, replyText) })
            repeat(2) { replyAction.actionIntent.send(context, 0, intent) }
            await("Reply written through Android RemoteInput") {
                Tasks.await(reply.get(Source.SERVER), 5, TimeUnit.SECONDS).getString("body") == replyText
            }

            val reminder = assignmentNotification.actions.single { it.title.toString() == "Remind Me" }
            reminder.actionIntent.send()
            await("Coursework alarm created") { AnnouncementNotifications.scheduledAt(context, student, link.reminderId) > System.currentTimeMillis() }
            val reminderWork = WorkManager.getInstance(context)
            await("First reminder action finished") {
                val work = reminderWork.getWorkInfosForUniqueWork("$ACADEMIC_REMIND/$student/$assignmentInbox/")
                    .get(5, TimeUnit.SECONDS)
                work.isNotEmpty() && work.all { it.state.isFinished }
            }
            val first = AnnouncementNotifications.scheduledAt(context, student, link.reminderId)
            reminder.actionIntent.send()
            await("Coursework alarm updated") { AnnouncementNotifications.scheduledAt(context, student, link.reminderId) > first }
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, student, assignmentInbox))

            assignmentNotification.actions.single { it.title.toString() == "Mark as Done" }.actionIntent.send()
            await("Coursework marked done and reminder cancelled") {
                Tasks.await(completion.get(Source.SERVER), 5, TimeUnit.SECONDS).getBoolean("done") == true &&
                    AnnouncementNotifications.scheduledAt(context, student, link.reminderId) == 0L
            }

            assignmentNotification.contentIntent.send()
            waitText("Academic assignment detail")
            compose.waitUntil(20_000) {
                compose.onAllNodes(hasContentDescription("Attached announcement image")).fetchSemanticsNodes().isNotEmpty()
            }
            println("StudyBuddy academic: Android image, text fallback, background RemoteInput, reminder replacement, completion and task link passed")
        } finally {
            AnnouncementNotifications.cancelReminder(context, student, link.reminderId)
            AnnouncementNotifications.cancelVisible(context)
        }
    }

    @Test fun announcementReminderOnlyShowsCancelForAnActiveAlarm() {
        signIn(student)
        AnnouncementNotifications.cancelReminder(context, student, assignmentInbox)
        val reminder = CourseworkLink(teacher, assignment).reminderId
        AnnouncementNotifications.cancelReminder(context, student, reminder)
        try {
            openStudentInbox()
            compose.onNode(hasText(assignmentTitle) and hasClickAction()).performScrollTo().performClick()
            waitText("Remind me")
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, student, reminder))
            compose.onNodeWithText("Remind me").performScrollTo().performClick()
            compose.onNodeWithText("Cancel scheduled reminder").assertDoesNotExist()
            compose.onNodeWithText("Save").performClick()
            waitText("Cancel scheduled reminder")
            assertTrue(AnnouncementNotifications.scheduledAt(context, student, reminder) > System.currentTimeMillis())
            compose.onNodeWithText("Close").performClick()
            compose.onNodeWithText("Edit reminder").performScrollTo().performClick()
            waitText("Cancel scheduled reminder")
            compose.onNodeWithText("Cancel scheduled reminder").performClick()
            compose.onNodeWithText("Cancel scheduled reminder").assertDoesNotExist()
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, student, reminder))
        } finally {
            AnnouncementNotifications.cancelReminder(context, student, reminder)
        }
    }

    @Test fun leavesExamNotificationForSystemPanelReply() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("panelReply") == "true")
        signIn(student)
        val manager = context.getSystemService(NotificationManager::class.java)
        val notice = postAndWait(manager, examInbox, examTitle)
        assertNotNull(notice.actions.single { it.title.toString() == "Reply" }.remoteInputs)
    }

    @Test fun teacherSeesTheStoredReply() {
        signIn(teacher)
        waitText("Teacher Home")
        compose.onNode(hasText("Notifications") and hasClickAction()).performClick()
        waitText("Received from the Android notification")
        waitText(assignmentTitle)
    }

    @Test fun teacherCourseworkShowsDeliverySummaries() {
        signIn(teacher)
        waitText("Teacher Home")
        compose.onNode(hasText("Lessons") and hasClickAction()).performClick()
        compose.onNode(hasText("Assignments and exams") and hasClickAction()).performClick()
        for (kind in listOf("assignment", "exam")) {
            val title = "Academic $kind detail"
            waitText(title)
            compose.onNode(hasText(title) and hasClickAction()).performScrollTo().performClick()
            waitText("Sent · FCM accepted")
            compose.onNodeWithText("No linked delivery recorded.").assertDoesNotExist()
            compose.onAllNodesWithText("Sent · FCM accepted").assertCountEquals(1)
            compose.onNodeWithText("Close").performClick()
        }
    }

    private fun signIn(uid: String) {
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        val role = if (uid == student) "student" else "teacher"
        Tasks.await(FirebaseConnection.auth().signInWithEmailAndPassword("$role-device@example.test", "DeviceTest123!"), 20, TimeUnit.SECONDS)
    }

    private fun postAndWait(manager: NotificationManager, id: String, title: String): Notification {
        val tag = "teacher_announcements:$student:$id"
        context.getSharedPreferences("announcement_push_receipts", 0).edit().remove("$student/$id").commit()
        AnnouncementNotifications.receive(context, student, id)
        var result: Notification? = null
        await("Notification with title $title") {
            result = manager.activeNotifications.singleOrNull { it.tag == tag }?.notification
            result?.extras?.getCharSequence(Notification.EXTRA_TITLE).toString() == title
        }
        return checkNotNull(result)
    }

    private fun await(label: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 25_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            if (predicate()) return
            SystemClock.sleep(150)
        }
        fail(label)
    }

    private fun waitText(label: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    }

    private fun openStudentInbox() {
        waitText("Sign out")
        if (compose.onAllNodesWithText("Teacher announcements").fetchSemanticsNodes().isEmpty()) {
            compose.onNode(hasText("Notifications") and hasClickAction()).performClick()
        }
        waitText(assignmentTitle)
    }
}
