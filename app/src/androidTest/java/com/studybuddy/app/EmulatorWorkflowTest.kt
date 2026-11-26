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
        val node = compose.onNodeWithText(text)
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
        compose.runOnUiThread { FirebaseConnection.auth().signOut() }
        login("Teacher", "WrongPassword")
        waitText("Sign-in failed. Check your email, password, and connection.")
        login("Teacher")
        waitText("Teacher Home")
        click("Manage lessons")
        waitText("Device verification course")
        click("Assign students (0)")
        compose.onNode(isToggleable()).performScrollTo().performClick()
        waitText("Assign students (1)")
        screenshot("teacher-course-membership")
        for (kind in listOf("assignment", "exam")) {
            click("New $kind")
            compose.onNodeWithText("Title").performTextInput("Created $kind from Android")
            compose.onNodeWithText("Description").performTextInput("Android UI verification details")
            click("Save")
            compose.waitUntil(15_000) { compose.onAllNodesWithText("Saving…").fetchSemanticsNodes().isEmpty() &&
                compose.onAllNodesWithText("Title").fetchSemanticsNodes().isEmpty() }
        }
        pressBack()
        waitText("Teacher Home")
        compose.onNodeWithText("Title").performScrollTo().performTextInput("Device announcement")
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Course-linked Android delivery verification")
        click("Link a lesson, assignment or exam")
        click("Lesson: Device verification course")
        click("Save draft")
        waitText("Device announcement")
        compose.onNodeWithText("Device announcement").performScrollTo().performClick()
        click("Send to students")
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
        waitText("Device announcement")
        compose.onNodeWithText("Device announcement").performScrollTo().performClick()
        waitText("Device verification course")
        compose.onNodeWithText("Device verification course").assertIsDisplayed()
        screenshot("student-linked-course")
        pressBack()
        waitText("Teacher announcements")
        val auth = FirebaseConnection.auth()
        val student = checkNotNull(auth.currentUser).uid
        org.junit.Assert.assertEquals("device_student", student)
        val inbox = Tasks.await(FirebaseConnection.firestore().collection("users").document(student)
            .collection("inbox").get(), 15, TimeUnit.SECONDS)
        org.junit.Assert.assertTrue(inbox.documents.any { it.getString("title") == "Device announcement" })
        println("StudyBuddy workflow: wrong password, teacher login, course assignment, assignment/exam creation, automatic local Function delivery, student login and linked course navigation passed")
    }
}