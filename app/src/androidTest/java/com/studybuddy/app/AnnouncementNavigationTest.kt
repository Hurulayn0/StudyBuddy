package com.studybuddy.app

import android.app.NotificationManager
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.FirebaseConnection
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

class AnnouncementNavigationTest {
    @Test fun systemNotificationOpensLinkedRecordOrUnavailableMessage() {
        val args = InstrumentationRegistry.getArguments()
        val id = args.getString("navigationInbox")
        val expected = args.getString("navigationExpected")
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS && id != null && expected != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val uid = checkNotNull(FirebaseConnection.auth().currentUser).uid
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        AnnouncementNotifications.receive(context, uid, checkNotNull(id))
        val deadline = SystemClock.elapsedRealtime() + 15_000
        var action = manager.activeNotifications.firstOrNull { it.tag == "teacher_announcements:$uid:$id" }?.notification?.contentIntent
        while (action == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(100)
            action = manager.activeNotifications.firstOrNull { it.tag == "teacher_announcements:$uid:$id" }?.notification?.contentIntent
        }
        assertNotNull("System notification should have a content intent", action)
        instrumentation.uiAutomation.executeShellCommand("cmd statusbar expand-notifications").close()
        val shadeDeadline = SystemClock.elapsedRealtime() + 10_000
        var bounds: Rect? = null
        while (bounds == null && SystemClock.elapsedRealtime() < shadeDeadline) {
            val title = instrumentation.uiAutomation.rootInActiveWindow
                ?.findAccessibilityNodeInfosByText("New teacher announcement")
                ?.firstOrNull { it.text?.toString() == "New teacher announcement" }
            if (title != null) bounds = Rect().also { title.getBoundsInScreen(it) }
            else SystemClock.sleep(100)
        }
        val tap = checkNotNull(bounds) { "Notification title was not visible in the shade" }
        val downAt = SystemClock.uptimeMillis()
        for (event in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            val touch = MotionEvent.obtain(downAt, SystemClock.uptimeMillis(), event,
                tap.exactCenterX(), tap.exactCenterY(), 0)
            try { assertTrue(instrumentation.uiAutomation.injectInputEvent(touch, true)) }
            finally { touch.recycle() }
        }
        val text = checkNotNull(expected)
        val detailDeadline = SystemClock.elapsedRealtime() + 20_000
        fun isVisible() = instrumentation.uiAutomation.rootInActiveWindow
            ?.findAccessibilityNodeInfosByText(text)?.any { it.text?.toString() == text } == true
        while (!isVisible() && SystemClock.elapsedRealtime() < detailDeadline) SystemClock.sleep(100)
        assertTrue("Linked view did not show: $text", isVisible())
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            File(context.filesDir, "linked-notification.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
    }
}
