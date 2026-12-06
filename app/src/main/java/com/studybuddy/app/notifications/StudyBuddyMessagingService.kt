package com.studybuddy.app.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.studybuddy.app.BuildConfig

class StudyBuddyMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        DeviceRegistration.tokenChanged(applicationContext, token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (BuildConfig.USE_FIREBASE_EMULATORS) return
        val data = message.data
        val inboxId = data["announcementId"]
        if (BuildConfig.DEBUG && data["type"] == "teacher_announcement" &&
            inboxId != null && inboxId.matches(Regex("[A-Za-z0-9_-]{1,160}"))) {
            android.util.Log.i("StudyBuddyFCM", "received messageId=${message.messageId} announcementId=$inboxId")
        }
        receiveTeacherAnnouncement(this, data)
    }
}

internal fun receiveTeacherAnnouncement(context: android.content.Context, data: Map<String, String>) {
    if (data["type"] != "teacher_announcement") return
    val uid = data["recipientUid"] ?: return
    val id = data["announcementId"] ?: return
    AnnouncementNotifications.receive(context, uid, id)
}
