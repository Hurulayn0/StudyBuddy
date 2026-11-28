package com.studybuddy.app

import android.graphics.Bitmap
import android.view.View
import android.widget.DatePicker
import android.widget.TimePicker
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click as tap
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.FirebaseConnection
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class EmulatorWorkflowTest {

    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenarioRule = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("deviceWorkflow") == "true"
    }
    private fun waitText(text: String) {
        compose.waitUntil(30_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun click(text: String, lessonAction: Boolean = false) {
        val action = hasText(text) and isEnabled() and hasClickAction()
        val matcher = if (lessonAction) action and hasAnyAncestor(hasTestTag("lesson-device_teacher/device_course")) else action
        compose.waitUntil(20_000) { compose.onAllNodes(matcher).fetchSemanticsNodes().size == 1 }
        val node = compose.onNode(matcher)
        try { node.performScrollTo() } catch (_: AssertionError) { /* Navigation bars need no scrolling. */ }
        node.performClick()
    }
    private fun screenshot(name: String) {
        compose.waitForIdle()
        android.os.SystemClock.sleep(300)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = checkNotNull(context.getExternalFilesDir("verification"))
        InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()?.let { bitmap ->
            File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }
    }
    private fun login(role: String, password: String = "DeviceTest123!") {
        waitText("Sign in to your account")
        compose.onNodeWithText("Email").performTextReplacement("${role.lowercase()}-device@example.test")
        compose.onNodeWithText("Password").performTextReplacement(password)
        click("$role sign-in")
    }

    @Test fun teacherSchedulesASingleStudentAnnouncement() {
        Tasks.await(FirebaseConnection.auth().signInWithEmailAndPassword("teacher-device@example.test", "DeviceTest123!"), 20, TimeUnit.SECONDS)
        waitText("Teacher Home")
        click("Create Announcement")
        val title = "Android scheduled ${System.currentTimeMillis()}"
        compose.onNodeWithText("Title").performScrollTo().performTextInput(title)
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Scheduled from the Android teacher UI")
        compose.onNodeWithText("Selected Students").assertExists()
        compose.onNodeWithTag("student-device_student").performScrollTo().performClick()
        click("Schedule")
        val due = ZonedDateTime.now().plusMinutes(3).truncatedTo(ChronoUnit.MINUTES)
        setPicker(DatePicker::class.java) { it.updateDate(due.year, due.monthValue - 1, due.dayOfMonth) }
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(tap())
        setPicker(TimePicker::class.java) { it.hour = due.hour; it.minute = due.minute }
        onView(withId(android.R.id.button1)).inRoot(isDialog()).perform(tap())
        click("Confirm schedule")
        waitText(title)
        val teacher = checkNotNull(FirebaseConnection.auth().currentUser).uid
        val documents = Tasks.await(FirebaseConnection.firestore().collection("users").document(teacher)
            .collection("announcements").whereEqualTo("title", title).get(Source.SERVER), 15, TimeUnit.SECONDS).documents
        val scheduled = documents.single()
        assertEquals("scheduled", scheduled.getString("status"))
        assertEquals(listOf("device_student"), scheduled.get("targets"))
        assertEquals(due.toInstant(), scheduled.getDate("scheduledFor")?.toInstant())
        assertNull(scheduled.getDate("sentAt"))
        println("StudyBuddy scheduled in Android: ${scheduled.id} due ${due.toInstant()}")
    }

    private fun <T : View> setPicker(type: Class<T>, update: (T) -> Unit) {
        onView(isAssignableFrom(type)).inRoot(isDialog()).perform(object : ViewAction {
            override fun getConstraints() = isAssignableFrom(type)
            override fun getDescription() = "Set ${type.simpleName} for the local schedule"
            override fun perform(controller: UiController, view: View) {
                update(checkNotNull(type.cast(view)))
                controller.loopMainThreadUntilIdle()
            }
        })
    }

    @Test fun teacherAssignmentCourseworkDeliveryAndStudentNavigation() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("deviceWorkflow") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        if (android.os.Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            instrumentation.targetContext.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        compose.runOnUiThread { FirebaseConnection.auth().signOut() }
        login("Teacher", "WrongPassword")
        waitText("Sign-in failed. Check your email, password, and connection.")
        login("Teacher")
        waitText("Teacher Home")
        click("Lessons")
        waitText("Device verification course")
        click("Select Students", lessonAction = true)
        click("Deselect All")
        compose.onNodeWithText("Search by name or email").assertDoesNotExist()
        compose.onNodeWithTag("student-device_student").performScrollTo().performClick()
        click("Deselect All")
        compose.onNodeWithTag("student-device_student").assertIsOff()
        click("Select All")
        compose.onNodeWithTag("student-device_second_student").assertIsOn()
        screenshot("teacher-course-membership")
        click("Save students")
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Cancel").fetchSemanticsNodes().isEmpty() }
        waitText("Local student")
        waitText("Second student")
        click("Assignments and exams")
        compose.onNodeWithText("Lesson Information").assertDoesNotExist()
        click("For lesson: Device verification course")
        click("Device verification course")
        val runId = System.currentTimeMillis()
        for (kind in listOf("assignment", "exam")) {
            click("New $kind")
            val courseworkTitle = "Android $kind $runId"
            compose.onNodeWithText("Title").performTextInput(courseworkTitle)
            compose.onNodeWithText("Description").performTextInput("Android UI verification details")
            click("Send Now")
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Saving…").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Title").fetchSemanticsNodes().isEmpty() }
            compose.waitUntil(15_000) { compose.onAllNodes(hasText(courseworkTitle) and hasClickAction()).fetchSemanticsNodes().size == 1 }
        }
        val lessonAnnouncementTitle = "Lesson announcement $runId"
        click("Home")
        click("Create Announcement")
        compose.onNodeWithText("Title").performScrollTo().performTextInput(lessonAnnouncementTitle)
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Sent from the shared announcement composer")
        click("Link a lesson, assignment or exam")
        click("Lesson: Device verification course")
        compose.onNodeWithText("Selected Students").assertExists()
        compose.onNodeWithText("Search by name or email").assertDoesNotExist()
        compose.onNodeWithTag("student-device_student").performScrollTo().performClick()
        click("Send Now")
        compose.waitUntil(15_000) {
            compose.onAllNodes(hasText(lessonAnnouncementTitle) and hasClickAction()).fetchSemanticsNodes().size == 1
        }
        val teacherAnnouncements = FirebaseConnection.firestore().collection("users").document("device_teacher").collection("announcements")
        val lessonAnnouncement = Tasks.await(teacherAnnouncements.whereEqualTo("title", lessonAnnouncementTitle)
            .get(Source.SERVER), 15, TimeUnit.SECONDS).documents.single()
        assertEquals("lesson", lessonAnnouncement.getString("linkKind"))
        assertEquals("device_course", lessonAnnouncement.getString("linkId"))
        assertEquals(listOf("device_student"), lessonAnnouncement.get("targets"))
        click("Home")
        waitText("Teacher Home")
        val announcementTitle = "Device announcement $runId"
        click("Create Announcement")
        compose.onNodeWithText("Title").performScrollTo().performTextInput(announcementTitle)
        compose.onNodeWithText("Description").performScrollTo().performTextInput("General Android delivery verification")
        compose.onNodeWithText("Selected Students").assertExists()
        compose.onNodeWithTag("student-device_student").performScrollTo().performClick()
        click("Send Now")
        waitText(announcementTitle)
        compose.onNodeWithText(announcementTitle).performScrollTo().performClick()
        waitText("Partial · Inbox saved, no registered devices")
        screenshot("teacher-delivery-status")
        click("Close")
        click("Sign out")
        login("Student")
        waitText("Hello, student-device!")
        click("Tasks")
        waitText("Device assignment")
        compose.onNodeWithText("Device assignment").performScrollTo().assertIsDisplayed()
        screenshot("student-coursework")
        click("Notifications")
        waitText(lessonAnnouncementTitle)
        compose.onNodeWithText(lessonAnnouncementTitle).performScrollTo().performClick()
        waitText("Device verification course")
        compose.onNodeWithText("Device verification course").assertIsDisplayed()
        screenshot("student-linked-course")
        click("Remind me")
        click("Save")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Reminder scheduled", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("student-reminder-scheduled")
        click("Cancel scheduled reminder")
        waitText("Reminder cancelled.")
        click("Close")
        click("‹ Back")
        waitText("Teacher announcements")
        val auth = FirebaseConnection.auth()
        val student = checkNotNull(auth.currentUser).uid
        org.junit.Assert.assertEquals("device_student", student)
        val inbox = Tasks.await(FirebaseConnection.firestore().collection("users").document(student)
            .collection("inbox").get(), 15, TimeUnit.SECONDS)
        org.junit.Assert.assertTrue(inbox.documents.any { it.getString("title") == announcementTitle })
        org.junit.Assert.assertTrue(inbox.documents.any { it.getString("title") == lessonAnnouncementTitle })
        println("StudyBuddy workflow: wrong password, teacher login, course assignment, assignment/exam creation, local worker delivery, student login and linked course navigation passed")
    }
}
