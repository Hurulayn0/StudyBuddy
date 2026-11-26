package com.studybuddy.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.TaskNotifications
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.FirebaseConnection
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SnoozeDeliveryTest {
    @Test fun announcementReminderCanBeEditedSnoozedAndCancelled() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("announcementReminder") == "true")
        val context = instrumentation.targetContext
        val manager = context.getSystemService(NotificationManager::class.java)
        val auth = FirebaseConnection.auth()
        val uid = Tasks.await(auth.signInWithEmailAndPassword(
            "student-device@example.test", "DeviceTest123!"), 20, TimeUnit.SECONDS).user!!.uid
        val id = "device_course"
        if (Build.VERSION.SDK_INT >= 31) {
            val shell = instrumentation.uiAutomation.executeShellCommand(
                "appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(shell).use { it.readBytes() }
        }
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        fun visible() = manager.activeNotifications.filter { it.tag == "announcement_reminders:$uid:$id" }
        fun waitUntil(condition: () -> Boolean) {
            val deadline = SystemClock.elapsedRealtime() + 15_000
            while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(75)
            assertTrue(condition())
        }
        try {
            val initial = System.currentTimeMillis() + 120_000
            assertTrue(AnnouncementNotifications.schedule(context, uid, id, initial))
            assertEquals(initial, AnnouncementNotifications.scheduledAt(context, uid, id))
            val edited = System.currentTimeMillis() + 5_000
            assertTrue(AnnouncementNotifications.schedule(context, uid, id, edited))
            assertEquals(edited, AnnouncementNotifications.scheduledAt(context, uid, id))
            waitUntil { visible().isNotEmpty() }
            val first = visible().single()
            assertTrue(first.postTime >= edited)
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, uid, id))
            val action = first.notification.actions.single { it.title.toString() == "Snooze 10 min" }
            val now = System.currentTimeMillis()
            action.actionIntent.send()
            waitUntil { AnnouncementNotifications.scheduledAt(context, uid, id) > 0 && visible().isEmpty() }
            val snoozed = AnnouncementNotifications.scheduledAt(context, uid, id)
            assertTrue(snoozed in (now + 600_000)..(now + 605_000))
            action.actionIntent.send()
            assertEquals(snoozed, AnnouncementNotifications.scheduledAt(context, uid, id))
            AnnouncementNotifications.cancelReminder(context, uid, id)
            assertEquals(0L, AnnouncementNotifications.scheduledAt(context, uid, id))
            println("StudyBuddy announcement scheduled=$edited delivered=${first.postTime} delta=${first.postTime - edited} snoozed=$snoozed cancelled=true")
        } finally {
            AnnouncementNotifications.cancelReminder(context, uid, id)
        }
    }

    @Test fun notificationActionReschedulesAndDeliversOnceAfterTenMinutes() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        assumeTrue(InstrumentationRegistry.getArguments().getString("realSnooze") == "true")
        val context = instrumentation.targetContext
        val manager = context.getSystemService(NotificationManager::class.java)
        val alarms = context.getSystemService(AlarmManager::class.java)
        if (Build.VERSION.SDK_INT >= 31) {
            val descriptor = instrumentation.uiAutomation.executeShellCommand(
                "appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
            val permissionDeadline = SystemClock.elapsedRealtime() + 5000
            while (!alarms.canScheduleExactAlarms() && SystemClock.elapsedRealtime() < permissionDeadline) SystemClock.sleep(100)
        }
        assertTrue("Enable exact alarms on the test device", Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms())
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        val original = TaskStore.load(context)
        val task = StudyTask((original.maxOfOrNull { it.id } ?: 0) + 100, "Snooze verification", "StudyBuddy")
        val id = 10000 + task.id
        val prefs = TaskStore.preferences(context)
        val key = "alarm_${task.id}"
        fun notification() = manager.activeNotifications.firstOrNull { it.id == id }
        try {
            assertTrue(TaskStore.save(context, original + task))
            TaskNotifications.show(context, task)
            val postDeadline = SystemClock.elapsedRealtime() + 5000
            while (notification() == null && SystemClock.elapsedRealtime() < postDeadline) SystemClock.sleep(100)
            val first = checkNotNull(notification())
            val action = first.notification.actions.single { it.title.toString() == "Snooze 10 min" }
            val elapsedStart = SystemClock.elapsedRealtime()
            val wallStart = System.currentTimeMillis()
            action.actionIntent.send()
            val scheduleDeadline = elapsedStart + 5_000
            while (!prefs.contains(key) && SystemClock.elapsedRealtime() < scheduleDeadline) SystemClock.sleep(50)
            val scheduled = prefs.getLong(key, 0)
            assertTrue(scheduled in (wallStart + 600_000)..(wallStart + 605_000))
            println("StudyBuddy snooze first=${first.postTime} clicked=$wallStart scheduled=$scheduled")
            val deadline = elapsedStart + 635_000
            while (SystemClock.elapsedRealtime() < deadline && notification()?.postTime.let { it == null || it == first.postTime }) {
                SystemClock.sleep(200)
            }
            val second = checkNotNull(notification()) { "No follow-up notification" }
            assertTrue("Follow-up must be a new post", second.postTime > first.postTime)
            assertTrue("Follow-up was posted too early", second.postTime >= scheduled)
            assertTrue("Follow-up was posted over 30 seconds late", second.postTime <= scheduled + 30_000)
            assertFalse(prefs.contains(key))
            assertEquals(1, manager.activeNotifications.count { it.id == id })
            instrumentation.uiAutomation.executeShellCommand("cmd statusbar expand-notifications").close()
            val shadeDeadline = SystemClock.elapsedRealtime() + 15_000
            fun reminderInShade() = instrumentation.uiAutomation.rootInActiveWindow
                ?.findAccessibilityNodeInfosByText(task.name)?.isNotEmpty() == true
            while (!reminderInShade() && SystemClock.elapsedRealtime() < shadeDeadline) SystemClock.sleep(200)
            val shadeVisible = reminderInShade()
            if (shadeVisible) instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
                File(context.filesDir, "snooze-follow-up.png").outputStream().use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                bitmap.recycle()
            }
            SystemClock.sleep(5_000)
            assertEquals(second.postTime, notification()?.postTime)
            println("StudyBuddy snooze second=${second.postTime} activeCount=1 pending=false shadeVisible=$shadeVisible")
        } finally {
            TaskNotifications.cancel(context, task.id)
            TaskStore.save(context, original)
            instrumentation.uiAutomation.executeShellCommand("cmd statusbar collapse").close()
        }
    }
}
