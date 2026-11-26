package com.studybuddy.app

import android.app.AlarmManager
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.NotificationActionReceiver
import com.studybuddy.app.notifications.PresentationDemo
import com.studybuddy.app.notifications.TaskNotifications
import org.junit.Assert.*
import org.junit.Test

class ReminderLifecycleTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun waitFor(message: String, timeout: Long = 5000, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertTrue(message, condition())
    }

    @Test fun oneMinuteReminderFiresOnceAndCompletionRemovesSummary() {
        allowNotifications()
        if (Build.VERSION.SDK_INT >= 31) {
            val descriptor = instrumentation.uiAutomation.executeShellCommand(
                "appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
            waitFor("Exact alarm access was not applied") {
                context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
            }
        }
        assertTrue("Exact alarm access required", Build.VERSION.SDK_INT < 31 ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms())
        val original = TaskStore.load(context)
        val firstId = (original.maxOfOrNull { it.id } ?: 0) + 500
        val first = StudyTask(firstId, "One minute verification", "StudyBuddy")
        val second = StudyTask(firstId + 1, "Summary verification", "StudyBuddy")
        val prefs = TaskStore.preferences(context)
        try {
            assertTrue(TaskStore.save(context, original + first + second))
            val at = System.currentTimeMillis() + 60_000
            TaskNotifications.schedule(context, first.id, at, true)
            assertEquals(at, prefs.getLong("alarm_${first.id}", 0))
            waitFor("One-minute alarm did not fire", 90_000) {
                manager.activeNotifications.any { it.id == 10000 + first.id }
            }
            val delivered = manager.activeNotifications.single { it.id == 10000 + first.id }
            println("StudyBuddy minute scheduled=$at delivered=${delivered.postTime} delta=${delivered.postTime - at}")
            assertTrue(delivered.postTime >= at)
            assertFalse(prefs.contains("alarm_${first.id}"))
            instrumentation.runOnMainSync {
                TaskAlarmReceiver().onReceive(context, Intent().putExtra("task_id", first.id))
            }
            SystemClock.sleep(1000)
            assertEquals(delivered.postTime, manager.activeNotifications.single { it.id == delivered.id }.postTime)
            assertTrue(TaskNotifications.show(context, second))
            waitFor("Grouped summary was not posted") { manager.activeNotifications.any { it.id == 9400 } }
            val summary = manager.activeNotifications.single { it.id == 9400 }.notification
            assertTrue(summary.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0)
            assertEquals(android.app.Notification.InboxStyle::class.java.name, summary.extras.getString("android.template"))
            assertEquals(android.app.Notification.BigTextStyle::class.java.name, delivered.notification.extras.getString("android.template"))
            assertEquals(delivered.notification.group, summary.group)
            val lines = summary.extras.getCharSequenceArray("android.textLines").orEmpty().map { it.toString() }
            assertTrue(lines.any { first.name in it })
            assertTrue(lines.any { second.name in it })
            delivered.notification.actions.single { it.title.toString() == "Complete" }.actionIntent.send()
            waitFor("Complete action did not update task") { TaskStore.load(context).any { it.id == first.id && it.done } }
            waitFor("Complete should remove the child and group summary") {
                manager.activeNotifications.none { it.id == 10000 + first.id || it.id == 9400 }
            }
            TaskNotifications.schedule(context, second.id, System.currentTimeMillis() + 60_000, true)
            TaskNotifications.cancel(context, second.id)
            assertFalse(prefs.contains("alarm_${second.id}"))
            waitFor("Cancel should remove the child and group summary") {
                manager.activeNotifications.none { it.id == 10000 + second.id || it.id == 9400 }
            }
        } finally {
            TaskNotifications.cancel(context, first.id)
            TaskNotifications.cancel(context, second.id)
            TaskStore.save(context, original)
        }
    }

    @Test fun directReplyProcessesTheSubmittedText() {
        allowNotifications()
        try {
            assertEquals("Direct reply demo posted.", PresentationDemo.show(context, "Direct reply"))
            waitFor("Direct Reply notification was not posted") {
                manager.activeNotifications.any { it.id == PresentationDemo.ID && it.notification.actions?.isNotEmpty() == true }
            }
            val notification = manager.activeNotifications.single { it.id == PresentationDemo.ID }.notification
            val action = notification.actions.single()
            val reply = Intent()
            RemoteInput.addResultsToIntent(action.remoteInputs, reply, Bundle().apply { putCharSequence("note", "Verified study note") })
            action.actionIntent.send(context, 0, reply)
            waitFor("Direct Reply result not received") {
                manager.activeNotifications.any { it.id == PresentationDemo.ID &&
                    it.notification.extras.getCharSequence("android.text")?.toString() == "Verified study note" }
            }
        } finally { manager.cancel(PresentationDemo.ID) }
    }
}