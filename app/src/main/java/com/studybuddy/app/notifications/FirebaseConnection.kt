package com.studybuddy.app.notifications

import android.content.Context
import com.google.firebase.FirebaseApp

object FirebaseConnection {
    fun initialize(context: Context): Boolean {
        AnnouncementNotifications.createChannels(context)
        return runCatching {
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)
    }
}
