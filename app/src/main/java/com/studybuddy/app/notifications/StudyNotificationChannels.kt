package com.studybuddy.app.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build

object StudyNotificationChannels {
    private const val LESSON = "demo_lessons"

    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(listOf(
            NotificationChannel(LESSON, "Study timer", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel("daily_reminder", "Daily Reminder", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel("studybuddy_reminders", "Assignment reminders", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel("study_goals", "Study goals", NotificationManager.IMPORTANCE_HIGH)
        ))
    }

    fun enabled(context: Context, channel: String): Boolean {
        channels(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        return (Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            manager.areNotificationsEnabled() && manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
    }
}
