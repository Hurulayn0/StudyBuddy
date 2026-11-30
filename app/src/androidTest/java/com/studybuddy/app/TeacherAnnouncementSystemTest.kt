package com.studybuddy.app

import android.Manifest
import android.app.NotificationManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.Settings
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.receiveTeacherAnnouncement
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class TeacherAnnouncementSystemTest {
    @Test
    fun permissionForegroundBackgroundAndDuplicateUseOneAndroidNotificationPath() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("verifyTeacherSystem") == "true")
        val context = instrumentation.targetContext
        val automation = instrumentation.uiAutomation
        fun shell(command: String) {
            ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).use { it.readBytes() }
        }
        val auth = FirebaseConnection.auth()
        val uid = Tasks.await(auth.signInWithEmailAndPassword(
            "student-device@example.test", "DeviceTest123!"), 15, TimeUnit.SECONDS).user!!.uid
        val manager = context.getSystemService(NotificationManager::class.java)
        fun deliver(recipient: String, id: String, type: String = "teacher_announcement") =
            receiveTeacherAnnouncement(context, mapOf("type" to type, "recipientUid" to recipient, "announcementId" to id))
        fun notification(id: String) = manager.activeNotifications.singleOrNull {
            it.tag == "teacher_announcements:$uid:$id"
        }
        fun waitForNotification(id: String): android.service.notification.StatusBarNotification {
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (SystemClock.elapsedRealtime() < deadline) {
                notification(id)?.let { return it }
                SystemClock.sleep(100)
            }
            error("Android did not post notification $id")
        }

        val blocked = UUID.randomUUID().toString()
        if (Build.VERSION.SDK_INT >= 33) {
            assertFalse("Start with POST_NOTIFICATIONS denied on a disposable emulator", AnnouncementNotifications.canNotify(context))
            deliver(uid, blocked)
            assertEquals(null, notification(blocked))
            automation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
            assertTrue(AnnouncementNotifications.canNotify(context))
        }
        ActivityScenario.launch(MainActivity::class.java).use {
            SystemClock.sleep(1200)
            val foreground = UUID.randomUUID().toString()
            deliver("another_student", foreground)
            deliver(uid, foreground, type = "unsupported")
            assertTrue(manager.activeNotifications.none { it.tag?.endsWith(":$foreground") == true })
            deliver(uid, foreground)
            val first = waitForNotification(foreground)
            val channel = manager.getNotificationChannel(first.notification.channelId)
            assertEquals(NotificationManager.IMPORTANCE_HIGH, channel.importance)
            assertEquals(Settings.System.DEFAULT_NOTIFICATION_URI, channel.sound)
            assertFalse(channel.canBypassDnd())
            assertNotNull(first.notification.contentIntent)
            android.util.Log.i("StudyBuddyNotificationTest", "foreground notification key=${first.key}")
            SystemClock.sleep(1500)
            automation.takeScreenshot()?.let { screenshot ->
                File(context.getExternalFilesDir("verification"), "teacher-heads-up.png").outputStream().use { output ->
                    screenshot.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
                }
                screenshot.recycle()
            }
            deliver(uid, foreground)
            assertEquals(first.postTime, waitForNotification(foreground).postTime)
            manager.cancel(first.tag, first.id)
            val cancellationDeadline = SystemClock.elapsedRealtime() + 5000
            while (notification(foreground) != null && SystemClock.elapsedRealtime() < cancellationDeadline) {
                SystemClock.sleep(50)
            }
            assertEquals(null, notification(foreground))
            deliver(uid, foreground)
            SystemClock.sleep(250)
            assertEquals(null, notification(foreground))

            shell("input keyevent KEYCODE_HOME")
            SystemClock.sleep(650)
            val background = UUID.randomUUID().toString()
            deliver(uid, background)
            waitForNotification(background)
            AnnouncementNotifications.cancelVisible(context)
        }
    }
}
