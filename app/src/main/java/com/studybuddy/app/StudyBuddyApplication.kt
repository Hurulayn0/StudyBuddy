package com.studybuddy.app

import android.app.Application
import com.studybuddy.app.notifications.FirebaseConnection

class StudyBuddyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        FirebaseConnection.initialize(this)
        // Recover persisted reminders when Android starts a fresh app process as well as after boot.
        com.studybuddy.app.notifications.TaskNotifications.restore(this)
        com.studybuddy.app.notifications.AnnouncementNotifications.restore(this)
        com.studybuddy.app.notifications.DailyReminder.schedule(this)
    }
}
