package com.studybuddy.app

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.FirebaseConnection
import java.io.File
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Explicit opt-in, isolated live accounts only. Host supplies and removes the private config. */
class LiveTwoDeviceTeacherTest {
    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenario = optInComposeRule({ compose }) {
        !BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("liveTwoDevice") == "true"
    }
    private fun waitText(text: String) = compose.waitUntil(30_000) {
        compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
    }
    private fun click(text: String) {
        compose.waitUntil(20_000) { compose.onAllNodes(hasText(text) and isEnabled()).fetchSemanticsNodes().size == 1 }
        val node = compose.onNode(hasText(text) and isEnabled())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }
    @Test fun registeredStudentsAppearWithoutTypingAndSelectedUidReceivesLessonAnnouncement() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val folder = checkNotNull(context.getExternalFilesDir("verification-private"))
        val config = JSONObject(File(folder, "live-config.json").readText())
        val uid = config.getString("uid")
        assertTrue(uid.startsWith("sbdual_"))
        assertEquals("Europe/Istanbul", TimeZone.getDefault().id)
        val auth = FirebaseConnection.auth()
        val previous = auth.currentUser?.uid
        if (config.optBoolean("clearPreviousDemoSession") && previous != null && previous != uid &&
            previous.matches(Regex("sbdual_[a-f0-9]{16}_(teacher|student|otherStudent)"))) {
            compose.runOnUiThread { auth.signOut() }
            android.os.SystemClock.sleep(1500)
        }
        assertTrue("Use a signed-out test emulator", auth.currentUser == null || auth.currentUser?.uid == uid)
        Tasks.await(auth.signInWithEmailAndPassword(config.getString("email"), config.getString("password")),30,TimeUnit.SECONDS)
        assertEquals(uid,auth.currentUser?.uid)
        waitText("Teacher Home")
        click("Manage lessons")
        waitText(config.getString("courseName"))
        click("Select Students")
        waitText(config.getString("studentEmail"))
        compose.onNodeWithText("Search by name or email").assertDoesNotExist()
        compose.onNodeWithTag("student-" + config.getString("studentUid")).assertExists()
        compose.onNodeWithTag("student-" + config.getString("otherStudentUid")).assertExists()
        click("Deselect All")
        compose.onNodeWithTag("student-" + config.getString("studentUid")).performScrollTo().performClick().assertIsOn()
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            File(folder,"teacher-student-list.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
        click("Save students")
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Cancel").fetchSemanticsNodes().isEmpty() }
        val teacher=FirebaseConnection.firestore().collection("users").document(uid)
        val course=teacher.collection("lessons").document(config.getString("courseId"))
        assertEquals(listOf(config.getString("studentUid")),Tasks.await(course.get(Source.SERVER),15,TimeUnit.SECONDS).get("students"))
        click("New announcement")
        compose.onNodeWithText("Title").performScrollTo().performTextInput(config.getString("title"))
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Sent from the teacher emulator to the student emulator.")
        click("Send Now")
        compose.waitUntil(20_000) { compose.onAllNodesWithText(config.getString("title")).fetchSemanticsNodes().isNotEmpty() }
        val sent=Tasks.await(teacher.collection("announcements").whereEqualTo("title",config.getString("title")).get(Source.SERVER),15,TimeUnit.SECONDS).documents.single()
        assertEquals("lesson",sent.getString("linkKind"))
        assertEquals(config.getString("courseId"),sent.getString("linkId"))
        File(folder,"teacher-result.json").writeText(JSONObject().put("announcementId",sent.id).put("selectedUidMatches",true).toString())
        println("PASS: registered students listed without typing; checkbox saved the correct UID; Send Now used the real teacher UI")
    }
}