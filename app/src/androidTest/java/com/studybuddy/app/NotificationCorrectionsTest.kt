package com.studybuddy.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Base64
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.decodeAnnouncementImage
import com.studybuddy.app.notifications.readAnnouncementImage
import com.studybuddy.app.notifications.userDocument
import java.io.File
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class NotificationCorrectionsTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val args get() = InstrumentationRegistry.getArguments()
    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenario = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS && args.getString("notificationCorrections") == "true"
    }

    @Test fun compressesAUriImageWithinTheFirestoreLimit() {
        val file = File.createTempFile("announcement-image", ".png", context.cacheDir)
        val bitmap = Bitmap.createBitmap(960, 720, Bitmap.Config.ARGB_8888)
        val noise = java.util.Random(32)
        val pixels = IntArray(bitmap.width * bitmap.height) { noise.nextInt() or 0xff000000.toInt() }
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        try {
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            assertTrue(file.length() > 36 * 1024L)
            val encoded = checkNotNull(readAnnouncementImage(context.contentResolver, Uri.fromFile(file)))
            assertTrue(Base64.decode(encoded, Base64.DEFAULT).size <= 36 * 1024)
            val decoded = checkNotNull(decodeAnnouncementImage(encoded))
            try { assertTrue(decoded.width in 1..512 && decoded.height in 1..512) }
            finally { decoded.recycle() }
            file.writeText("Invalid image")
            assertNull(readAnnouncementImage(context.contentResolver, Uri.fromFile(file)))
        } finally {
            bitmap.recycle()
            file.delete()
        }
    }

    @Test fun teacherKeepsSeparateLessonAndCourseworkScreensAndSendsToOneStudent() {
        signIn("teacher")
        waitText("Teacher Home")
        click("Lessons")
        waitText("Lesson management")
        compose.onNodeWithText("New assignment").assertDoesNotExist()
        click("Assignments and exams")
        waitText("New assignment")
        waitText("New exam")
        compose.onNodeWithText("Lesson Information").assertDoesNotExist()
        click("Home")
        click("Create Announcement")
        val title = checkNotNull(args.getString("testAnnouncementTitle"))
        compose.onNodeWithText("Title").performTextInput(title)
        compose.onNodeWithText("Description").performTextInput("Plain text from the local teacher emulator")
        click("Selected Students")
        compose.onNodeWithTag("student-device_student").performScrollTo().performClick().assertIsOn()
        click("Send Now")
        waitText(title)
        val written = Tasks.await(userDocument("device_teacher").collection("announcements").whereEqualTo("title", title)
            .get(Source.SERVER), 15, TimeUnit.SECONDS).documents.single()
        assertEquals(listOf("device_student"), written.get("targets"))
        assertNull(written.getString("imageJpeg"))
    }

    @Test fun studentReceivesOneSystemNotificationFromANewInboxRecord() {
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        signIn("student")
        waitText("Hello, student-device!")
        click("Notifications")
        waitText("Verification general")
        val title = checkNotNull(args.getString("testAnnouncementTitle"))
        android.util.Log.i("StudyBuddyUiCorrections", "Student inbox is ready for $title")
        waitText(title, 110_000)
        val inbox = Tasks.await(userDocument("device_student").collection("inbox").whereEqualTo("title", title)
            .get(Source.SERVER), 15, TimeUnit.SECONDS).documents.single()
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = "teacher_announcements:device_student:${inbox.id}"
        compose.waitUntil(20_000) {
            manager.activeNotifications.count {
                it.tag == tag && it.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() == title
            } == 1
        }
        val status = manager.activeNotifications.single { it.tag == tag }
        val channel = manager.getNotificationChannel(status.notification.channelId)
        assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
        assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, channel.sound)
        assertTrue(channel.shouldVibrate())
        android.util.Log.i("StudyBuddyUiCorrections", "Android posted notification ${status.key}")
        instrumentation.uiAutomation.takeScreenshot()?.let { screenshot ->
            File(checkNotNull(context.getExternalFilesDir("verification")), "notification-alert.png").outputStream().use {
                screenshot.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            screenshot.recycle()
        }
        status.notification.contentIntent.send()
        waitText("Plain text from the local teacher emulator")
        assertTrue(manager.activeNotifications.count { it.tag == tag } <= 1)
    }

    private fun signIn(role: String) {
        Tasks.await(FirebaseConnection.auth().signInWithEmailAndPassword("$role-device@example.test", "DeviceTest123!"),
            20, TimeUnit.SECONDS)
    }

    private fun waitText(label: String, millis: Long = 30_000) = compose.waitUntil(millis) {
        compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    }

    private fun click(label: String) {
        val action = hasText(label) and hasClickAction() and isEnabled()
        compose.waitUntil(20_000) { compose.onAllNodes(action).fetchSemanticsNodes().size == 1 }
        val node = compose.onNode(action)
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }
}
