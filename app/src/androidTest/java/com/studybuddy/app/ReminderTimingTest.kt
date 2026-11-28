package com.studybuddy.app

import android.app.NotificationManager
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.FirebaseConnection
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class ReminderTimingTest {
    @Test fun chosenTimeFiresExactlyAndUsesAnAlertingChannel() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS)
        val instrumentation=InstrumentationRegistry.getInstrumentation()
        val context=instrumentation.targetContext
        instrumentation.uiAutomation.serviceInfo=instrumentation.uiAutomation.serviceInfo.apply {
            flags=flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
        }
        FirebaseConnection.initialize(context)
        val until=SystemClock.elapsedRealtime()+5000
        while(FirebaseConnection.auth().currentUser==null && SystemClock.elapsedRealtime()<until) SystemClock.sleep(50)
        val uid=checkNotNull(FirebaseConnection.auth().currentUser).uid
        assertEquals("device_student",uid)
        assertTrue("Test emulator must allow exact alarms",AnnouncementNotifications.exactAlarmsAllowed(context))
        AnnouncementNotifications.createChannels(context)
        val manager=context.getSystemService(NotificationManager::class.java)
        val channel=manager.getNotificationChannel(AnnouncementNotifications.reminderChannel(manager))
        assertEquals(NotificationManager.IMPORTANCE_HIGH,channel.importance)
        assertNotNull(channel.sound)
        val id="manual_timing_check"
        AnnouncementNotifications.cancelReminder(context,uid,id)
        val due=System.currentTimeMillis()+20000
        assertTrue(AnnouncementNotifications.schedule(context,uid,id,due))
        assertEquals(due,AnnouncementNotifications.scheduledAt(context,uid,id))
        val deadline=SystemClock.elapsedRealtime()+35000
        while(SystemClock.elapsedRealtime()<deadline && manager.activeNotifications.none { it.tag=="announcement_reminders:$uid:$id" }) SystemClock.sleep(50)
        val posted=manager.activeNotifications.single { it.tag=="announcement_reminders:$uid:$id" }
        assertTrue("Reminder arrived early",posted.postTime>=due)
        assertTrue("Exact alarm was late: ${posted.postTime-due} ms",posted.postTime-due<4000)
        assertEquals(channel.id,posted.notification.channelId)
        assertEquals(0L,AnnouncementNotifications.scheduledAt(context,uid,id))
        fun containsReminder(node: android.view.accessibility.AccessibilityNodeInfo?): Boolean {
            if (node == null) return false
            if (node.packageName?.toString() == "com.android.systemui" && node.text?.toString() == "Announcement reminder") return true
            for (index in 0 until node.childCount) if (containsReminder(node.getChild(index))) return true
            return false
        }
        val visibleDeadline=SystemClock.elapsedRealtime()+4000
        while(SystemClock.elapsedRealtime()<visibleDeadline && instrumentation.uiAutomation.windows.none { containsReminder(it.root) }) SystemClock.sleep(50)
        assertTrue("Heads-up reminder must be visible in System UI",instrumentation.uiAutomation.windows.any { containsReminder(it.root) })
        val dir=checkNotNull(context.getExternalFilesDir("verification"))
        java.io.File(dir,"reminder-timing.txt").writeText("due=$due posted=${posted.postTime} delayMs=${posted.postTime-due}")
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            try { java.io.File(dir,"reminder-heads-up.png").outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) } }
            finally { bitmap.recycle() }
        }
        manager.cancel("announcement_reminders:$uid:$id",9500)
        println("PASS: reminder due=$due posted=${posted.postTime} delayMs=${posted.postTime-due}; HIGH channel with sound")
    }
}
