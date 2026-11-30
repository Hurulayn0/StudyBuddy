package com.studybuddy.app.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class StudyBuddyMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        DeviceRegistration.tokenChanged(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (com.studybuddy.app.BuildConfig.USE_FIREBASE_EMULATORS) return
        if (com.studybuddy.app.BuildConfig.DEBUG) {
            android.util.Log.i("StudyBuddyFCM", "received messageId=${message.messageId}")
        }
        receiveTeacherAnnouncement(this, message.data)
    }
}

internal fun receiveTeacherAnnouncement(context: android.content.Context, data: Map<String, String>) {
    if (data["type"] != "teacher_announcement") return
    val uid = data["recipientUid"] ?: return
    val id = data["announcementId"] ?: return
    AnnouncementNotifications.receive(context, uid, id, conversation = data["conversation"] == "true")
}
