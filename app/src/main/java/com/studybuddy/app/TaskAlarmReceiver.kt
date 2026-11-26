package com.studybuddy.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.studybuddy.app.notifications.TaskNotifications

class TaskAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED)) {
            TaskNotifications.restore(context)
            return
        }
        val id = intent.getIntExtra("task_id", -1)
        val prefs = TaskStore.preferences(context)
        val scheduledAt = prefs.getLong("alarm_$id", 0)
        if (scheduledAt == 0L || scheduledAt > System.currentTimeMillis()) return
        prefs.edit().remove("alarm_$id").commit()
        val task = TaskStore.load(context).firstOrNull { it.id == id && !it.done } ?: return
        TaskNotifications.show(context, task)
    }
}
