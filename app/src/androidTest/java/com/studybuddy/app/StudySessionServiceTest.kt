package com.studybuddy.app

import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.LessonEvents
import com.studybuddy.app.notifications.StudySessionService
import org.junit.Assert.*
import org.junit.Test

class StudySessionServiceTest {
    @Test fun serviceContinuesInBackgroundAndNotificationActionsPauseResumeAndStop() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val prefs = LessonEvents.prefs(context)
        val original = prefs.all.toMap()
        val manager = context.getSystemService(NotificationManager::class.java)
        fun awaitState(phase: String, notification: Boolean = true) {
            val expectedAction = if (phase == "paused") "Resume" else "Pause"
            fun notificationMatches(): Boolean {
                val active = manager.activeNotifications.singleOrNull { it.id == 8100 }?.notification
                if (!notification) return active == null
                return active?.actions?.any { it.title.toString() == expectedAction } == true
            }
            val deadline = SystemClock.elapsedRealtime() + 8000
            while (SystemClock.elapsedRealtime() < deadline && (LessonEvents.state(context).phase != phase ||
                !notificationMatches())) SystemClock.sleep(100)
            assertEquals(phase, LessonEvents.state(context).phase)
            assertTrue("Timer notification did not match phase $phase", notificationMatches())
        }
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        prefs.edit().clear().putString("phase", "idle").putString("course", "Service verification").putInt("goal_minutes", 25).commit()
        try {
            ActivityScenario.launch(LessonActivity::class.java).use { activity ->
                activity.onActivity { StudySessionService.request(it, "start") }
                awaitState("running")
                val initial = manager.activeNotifications.single { it.id == 8100 }.notification
                assertEquals(1000, initial.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
                assertFalse(initial.extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE))
                activity.moveToState(Lifecycle.State.CREATED)
                val progressDeadline = SystemClock.elapsedRealtime() + 6000
                while (manager.activeNotifications.single { it.id == 8100 }.notification.extras
                        .getInt(Notification.EXTRA_PROGRESS) <= initial.extras.getInt(Notification.EXTRA_PROGRESS) &&
                    SystemClock.elapsedRealtime() < progressDeadline) SystemClock.sleep(150)
                activity.moveToState(Lifecycle.State.RESUMED)
                val notification = manager.activeNotifications.single { it.id == 8100 }.notification
                assertTrue(LessonEvents.state(context).elapsed(SystemClock.elapsedRealtime()) >= 1000)
                assertTrue(notification.extras.getInt(Notification.EXTRA_PROGRESS) > initial.extras.getInt(Notification.EXTRA_PROGRESS))
                val progressText = notification.extras.getCharSequence(Notification.EXTRA_TEXT).toString()
                assertTrue(progressText.contains("Elapsed") && progressText.contains("Remaining"))
                assertTrue(notification.flags and Notification.FLAG_ONGOING_EVENT != 0)
                notification.actions.single { it.title.toString() == "Pause" }.actionIntent.send()
                awaitState("paused")
                val elapsed = LessonEvents.state(context).elapsed(SystemClock.elapsedRealtime())
                SystemClock.sleep(500)
                assertEquals(elapsed, LessonEvents.state(context).elapsed(SystemClock.elapsedRealtime()))
                manager.activeNotifications.single { it.id == 8100 }.notification.actions
                    .single { it.title.toString() == "Resume" }.actionIntent.send()
                awaitState("running")
                manager.activeNotifications.single { it.id == 8100 }.notification.actions
                    .single { it.title.toString() == "Finish" }.actionIntent.send()
                awaitState("finished", false)
                assertFalse(prefs.contains("service_error"))
            }
        } finally {
            context.stopService(Intent(context, StudySessionService::class.java))
            manager.cancel(8100)
            val edit = prefs.edit().clear()
            for ((key, value) in original) when (value) {
                is String -> edit.putString(key, value)
                is Int -> edit.putInt(key, value)
                is Long -> edit.putLong(key, value)
                is Boolean -> edit.putBoolean(key, value)
                is Float -> edit.putFloat(key, value)
            }
            edit.commit()
        }
    }
}
