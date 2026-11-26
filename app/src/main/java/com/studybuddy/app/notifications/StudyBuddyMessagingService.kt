package com.studybuddy.app.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class StudyBuddyMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        DeviceRegistration.tokenChanged(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (com.studybuddy.app.BuildConfig.USE_FIREBASE_EMULATORS) return
        val data = message.data
        if (data["type"] != "teacher_announcement") return
        val uid = data["recipientUid"] ?: return
        val id = data["announcementId"] ?: return
        AnnouncementNotifications.receive(this, uid, id)
    }
}
