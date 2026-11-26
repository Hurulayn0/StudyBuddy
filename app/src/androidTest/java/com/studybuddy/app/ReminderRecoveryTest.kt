package com.studybuddy.app

import android.app.AlarmManager
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.TaskNotifications
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

// Two explicit phases allow the host to reboot the actual device between tests.
class ReminderRecoveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val fixture = context.getSharedPreferences("recovery_test_fixture", 0)

    @Test fun prepareBeforeReboot() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("recoveryPhase") == "prepare")
        assertFalse("An unfinished recovery fixture already exists", fixture.contains("id"))
        if (Build.VERSION.SDK_INT >= 31) {
            val descriptor = instrumentation.uiAutomation.executeShellCommand(
                "appops set ${context.packageName} SCHEDULE_EXACT_ALARM allow")
            android.os.ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { it.readBytes() }
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (!context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() &&
                SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        }
        val tasks = TaskStore.load(context)
        val id = (tasks.maxOfOrNull { it.id } ?: 0) + 800
        val at = System.currentTimeMillis() + 900_000
        val prefs = TaskStore.preferences(context)
        fixture.edit().putInt("id", id).putLong("at", at)
            .putBoolean("hadTasks", prefs.contains("tasks"))
            .putString("originalTasks", prefs.getString("tasks", null)).commit()
        assertTrue(TaskStore.save(context, tasks + StudyTask(id, "Reboot verification", "StudyBuddy")))
        TaskNotifications.schedule(context, id, at, true)
        assertEquals(at, prefs.getLong("alarm_$id", 0))
        val disk = java.io.File(context.applicationInfo.dataDir, "shared_prefs/study_tasks.xml").readText()
        assertTrue("Alarm time must reach disk before scheduling returns", disk.contains("name=\"alarm_$id\""))
        if (BuildConfig.USE_FIREBASE_EMULATORS) {
            com.studybuddy.app.notifications.AnnouncementNotifications.schedule(context, "device_student", "device_course", at)
            fixture.edit().putBoolean("announcement", true).commit()
            assertEquals(at, com.studybuddy.app.notifications.AnnouncementNotifications.scheduledAt(context, "device_student", "device_course"))
            val reminderDisk = java.io.File(context.applicationInfo.dataDir, "shared_prefs/scheduled_announcements.xml").readText()
            assertTrue(reminderDisk.contains("value=\"$at\""))
        }
        println("StudyBuddy recovery prepared id=$id scheduled=$at")
    }

    @Test fun verifyAfterRebootAndTimezoneChange() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("recoveryPhase") == "verify")
        val id = fixture.getInt("id", -1)
        assertTrue("Prepare phase must run first", id >= 0)
        try {
            val at = fixture.getLong("at", 0)
            assertTrue(at > System.currentTimeMillis())
            assertEquals(at, TaskStore.preferences(context).getLong("alarm_$id", 0))
            assertTrue(TaskStore.load(context).any { it.id == id && !it.done })
            if (fixture.getBoolean("announcement", false)) assertEquals(at,
                com.studybuddy.app.notifications.AnnouncementNotifications.scheduledAt(context, "device_student", "device_course"))
            println("StudyBuddy recovery verified id=$id scheduled=$at after real reboot/timezone changes")
        } finally {
            TaskNotifications.cancel(context, id)
            if (fixture.getBoolean("announcement", false))
                com.studybuddy.app.notifications.AnnouncementNotifications.cancelReminder(context, "device_student", "device_course")
            val edit = TaskStore.preferences(context).edit()
            if (fixture.getBoolean("hadTasks", false)) edit.putString("tasks", fixture.getString("originalTasks", null))
            else edit.remove("tasks")
            edit.commit()
            fixture.edit().clear().commit()
        }
    }
}