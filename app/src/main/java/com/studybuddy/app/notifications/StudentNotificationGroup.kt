package com.studybuddy.app.notifications

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.studybuddy.app.MainActivity
import com.studybuddy.app.R

internal object StudentNotificationGroup {
    const val CHILD = "studybuddy.group_child"
    const val CHANGED = "com.studybuddy.app.STUDENT_NOTIFICATIONS_CHANGED"
    private const val SUMMARY_ID = 9501
    private val handler = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null

    private fun groupKey(uid: String) = "student_announcements:$uid"
    fun groupForChild(manager: NotificationManager, uid: String, tag: String): String? =
        groupKey(uid).takeIf {
            manager.activeNotifications.any { notice ->
                notice.tag != tag && notice.notification.extras.getString(CHILD) == uid
            }
        }
    private fun uri(uid: String, id: String) = Uri.Builder().scheme("studybuddy")
        .authority("student-notifications").appendPath(uid).appendPath(id).build()

    fun deleteIntent(context: Context, uid: String, id: String): PendingIntent =
        PendingIntent.getBroadcast(context, 0, Intent(context, AnnouncementReminderReceiver::class.java)
            .setAction(CHANGED).setData(uri(uid, id)).putExtra("uid", uid), PendingIntent.FLAG_IMMUTABLE)

    @Synchronized
    fun refresh(context: Context, uid: String, retries: Int = 3) {
        val app = context.applicationContext
        pending?.let(handler::removeCallbacks)
        val update = Runnable { runCatching { sync(app, uid, retries) } }
        pending = update
        handler.postDelayed(update, 300)
    }

    private fun sync(context: Context, uid: String, retries: Int) {
        if (FirebaseConnection.auth().currentUser?.uid != uid || !AnnouncementNotifications.canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val key = groupKey(uid)
        val active = manager.activeNotifications
        val children = active.filter { it.notification.extras.getString(CHILD) == uid }
            .sortedByDescending { it.notification.`when` }
        val hasSummary = active.any { it.id == SUMMARY_ID && it.tag == key }
        if (children.size < 2 && !hasSummary) return
        val expectedGroup = key.takeIf { children.size >= 2 }
        val changes = children.filter { it.notification.group != expectedGroup }
        changes.forEach { child ->
            if (manager.activeNotifications.none { it.key == child.key }) return@forEach
            val builder = Notification.Builder.recoverBuilder(context, child.notification)
                .setGroup(expectedGroup).setGroupAlertBehavior(Notification.GROUP_ALERT_CHILDREN)
                .setOnlyAlertOnce(true)
            // Recreate the app layout from its fields. The posted view can already contain a system wrapper.
            child.notification.courseworkNotificationLayout(context)?.let(builder::setCustomBigContentView)
            manager.notify(child.tag, child.id, builder.build())
        }
        if (changes.isNotEmpty() && retries > 0) {
            refresh(context, uid, retries - 1)
            return
        }
        if (expectedGroup == null) {
            // Cancelling an Android summary also cancels its grouped children. Wait for the
            // standalone child's update to reach NotificationManager before removing the summary.
            if (changes.isEmpty()) manager.cancel(key, SUMMARY_ID)
            return
        }
        val count = context.resources.getQuantityString(R.plurals.student_notification_count, children.size, children.size)
        val style = NotificationCompat.InboxStyle().setBigContentTitle(count)
        children.take(5).forEach { child ->
            child.notification.extras.getCharSequence(Notification.EXTRA_TITLE)
                ?.toString()?.replace(Regex("\\s+"), " ")?.trim()
                ?.takeIf(String::isNotEmpty)?.let(style::addLine)
        }
        val openInbox = Intent(context, MainActivity::class.java).setData(uri(uid, "inbox"))
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("student_inbox_uid", uid)
        val open = PendingIntent.getActivity(context, 0, openInbox, PendingIntent.FLAG_IMMUTABLE)
        val summary = NotificationCompat.Builder(context, children.first().notification.channelId)
            .setSmallIcon(R.drawable.ic_notification_book).setContentTitle(context.getString(R.string.app_name))
            .setContentText(count).setNumber(children.size)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setStyle(style).setGroup(key).setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN).setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(open).setDeleteIntent(deleteIntent(context, uid, "summary"))
        manager.notify(key, SUMMARY_ID, summary.build())
    }

    fun isSummary(id: Int, tag: String?) = id == SUMMARY_ID && tag?.startsWith("student_announcements:") == true
}
