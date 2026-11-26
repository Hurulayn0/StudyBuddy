package com.studybuddy.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.TaskNotifications
import java.io.File
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class SnoozeDeliveryTest {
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
