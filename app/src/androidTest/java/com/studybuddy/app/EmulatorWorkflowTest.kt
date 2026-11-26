package com.studybuddy.app

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.espresso.Espresso.pressBack
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.FirebaseConnection
import com.google.android.gms.tasks.Tasks
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.concurrent.TimeUnit

class EmulatorWorkflowTest {

    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenarioRule = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("deviceWorkflow") == "true"
    }
    private fun waitText(text: String) {
        compose.waitUntil(30_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun click(text: String) {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().size == 1 }
        val node = compose.onNode(hasText(text) and isEnabled())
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
        click("Manage lessons")
        waitText("Device verification course")
        click("Select Students")
        click("Deselect All")
        compose.onNodeWithText("Search by name or email").performTextInput("student-device@example.test")
        compose.onNode(isToggleable()).performScrollTo().performClick()
        click("Deselect All")
        click("Select All")
        compose.onNodeWithText("Search by name or email").performTextReplacement("")
        screenshot("teacher-course-membership")
        click("Save students")
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Cancel").fetchSemanticsNodes().isEmpty() }
        waitText("Local student")
        waitText("Second student")
        val runId = System.currentTimeMillis()
        for (kind in listOf("assignment", "exam")) {
            click("New $kind")
            val courseworkTitle = "Android $kind $runId"
            compose.onNodeWithText("Title").performTextInput(courseworkTitle)
            compose.onNodeWithText("Description").performTextInput("Android UI verification details")
            click("Send Now")
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Saving…").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Title").fetchSemanticsNodes().isEmpty() }
            compose.waitUntil(15_000) { compose.onAllNodesWithText(courseworkTitle).fetchSemanticsNodes().size >= 2 }
        }
        val lessonAnnouncementTitle = "Lesson announcement $runId"
        click("New announcement")
        compose.onNodeWithText("Title").performScrollTo().performTextInput(lessonAnnouncementTitle)
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Sent from Lesson Management")
        click("Selected Students")
        compose.onNodeWithText("Search by name or email").performScrollTo().performTextInput("student-device@example.test")
        compose.onNode(isToggleable()).performScrollTo().performClick()
        click("Send Now")
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText(lessonAnnouncementTitle).fetchSemanticsNodes().size >= 2
        }
        pressBack()
        waitText("Teacher Home")
        val announcementTitle = "Device announcement $runId"
        compose.onNodeWithText("Title").performScrollTo().performTextInput(announcementTitle)
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Course-linked Android delivery verification")
        click("Link a lesson, assignment or exam")
        click("Lesson: Device verification course")
        click("Send Now")
        waitText(announcementTitle)
        compose.onNodeWithText(announcementTitle).performScrollTo().performClick()
        waitText("Partial · Inbox saved, no registered devices")
        screenshot("teacher-delivery-status")
        click("Close")
        click("Sign out")
        login("Student")
        waitText("Hello, student-device! ✨")
        click("Tasks")
        waitText("Device assignment")
        compose.onNodeWithText("Device assignment").performScrollTo().assertIsDisplayed()
        screenshot("student-coursework")
        click("Notifications")
        waitText(announcementTitle)
        compose.onNodeWithText(announcementTitle).performScrollTo().performClick()
        waitText("Device verification course")
        compose.onNodeWithText("Device verification course").assertIsDisplayed()
        screenshot("student-linked-course")
        click("Schedule reminder")
        click("Save")
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Reminder scheduled", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        screenshot("student-reminder-scheduled")
        click("Cancel scheduled reminder")
        waitText("Reminder cancelled.")
        click("Close")
        pressBack()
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