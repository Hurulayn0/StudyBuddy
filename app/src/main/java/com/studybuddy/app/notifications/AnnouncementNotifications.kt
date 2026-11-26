package com.studybuddy.app.notifications

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import com.studybuddy.app.R

internal object AnnouncementNotifications {
    private const val PUSH = "teacher_announcements"
    private const val REMINDER = "announcement_reminders"
    private const val NOTIFICATION_ID = 9500
    const val SNOOZE_ACTION = "com.studybuddy.app.SNOOZE_ANNOUNCEMENT"
    private const val DEDUP_WINDOW = 2 * 24 * 60 * 60 * 1000L
    private val idPattern = Regex("[A-Za-z0-9_-]{1,150}")

    fun createChannels(context: Context) {
        context.getSystemService(NotificationManager::class.java).createNotificationChannels(
            listOf(
                NotificationChannel(PUSH, "Teacher announcements", NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(REMINDER, "Personal announcement reminders", NotificationManager.IMPORTANCE_DEFAULT),
            )
        )
    }

    fun canNotify(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    @Synchronized
    fun receive(context: Context, uid: String, id: String) {
        if (!authorized(uid, id) || !canNotify(context)) return
        val prefs = context.getSharedPreferences("announcement_push_receipts", Context.MODE_PRIVATE)
        val key = "$uid/$id"
        val now = System.currentTimeMillis()
        if (prefs.contains(key)) return
        val update = prefs.edit().putLong(key, now)
        prefs.all.forEach { (entry, timestamp) ->
            if (timestamp is Long && now - timestamp > DEDUP_WINDOW) update.remove(entry)
        }
        if (update.commit()) show(context, uid, id, PUSH)
    }

    private fun reminderIntent(context: Context, uid: String, id: String): PendingIntent {
        val intent = Intent(context, AnnouncementReminderReceiver::class.java)
            .setData(uri(uid, id)).putExtra("uid", uid).putExtra("announcement_id", id)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun reminders(context: Context) = context.getSharedPreferences("scheduled_announcements", Context.MODE_PRIVATE)

    fun scheduledAt(context: Context, uid: String, id: String): Long =
        reminders(context).getLong(uri(uid, id).toString(), 0)

    @Synchronized
    fun cancelReminder(context: Context, uid: String, id: String) {
        reminders(context).edit().remove(uri(uid, id).toString()).commit()
        context.getSystemService(AlarmManager::class.java).cancel(reminderIntent(context, uid, id))
        context.getSystemService(NotificationManager::class.java).cancel("$REMINDER:$uid:$id", NOTIFICATION_ID)
    }

    @Synchronized
    fun restore(context: Context) {
        reminders(context).all.forEach { (key, time) ->
            val parts = Uri.parse(key).pathSegments
            if (parts.size == 2 && time is Long) {
                if (time > System.currentTimeMillis()) schedule(context, parts[0], parts[1], time)
                else remind(context, parts[0], parts[1])
            }
        }
    }

    @Synchronized
    fun schedule(context: Context, uid: String, id: String, at: Long): Boolean {
        reminders(context).edit().putLong(uri(uid, id).toString(), at).commit()
        val alarms = context.getSystemService(AlarmManager::class.java)
        val pending = reminderIntent(context, uid, id)
        try {
            if (Build.VERSION.SDK_INT < 31 || alarms.canScheduleExactAlarms()) {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
                return true
            }
        } catch (_: SecurityException) {
            // Exact alarm access can change between the check and the scheduling call.
        }
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        return false
    }

    @Synchronized
    fun remind(context: Context, uid: String, id: String) {
        val key = uri(uid, id).toString()
        val at = reminders(context).getLong(key, 0)
        if (at == 0L || at > System.currentTimeMillis()) return
        reminders(context).edit().remove(key).commit()
        if (authorized(uid, id) && canNotify(context)) show(context, uid, id, REMINDER)
    }

    @Synchronized
    fun snoozeReminder(context: Context, uid: String, id: String) {
        if (!authorized(uid, id) || scheduledAt(context, uid, id) != 0L) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = "$REMINDER:$uid:$id"
        if (manager.activeNotifications.none { it.id == NOTIFICATION_ID && it.tag == tag }) return
        schedule(context, uid, id, System.currentTimeMillis() + 10 * 60_000L)
        manager.cancel(tag, NOTIFICATION_ID)
    }

    private fun authorized(uid: String, id: String): Boolean =
        idPattern.matches(id) && runCatching { FirebaseConnection.auth().currentUser?.uid == uid }.getOrDefault(false)

    private fun uri(uid: String, id: String) = Uri.Builder().scheme("studybuddy")
        .authority("announcement").appendPath(uid).appendPath(id).build()

    private fun show(context: Context, uid: String, id: String, channel: String) {
        val open = android.app.TaskStackBuilder.create(context).addNextIntentWithParentStack(
            Intent(context, PushInboxActivity::class.java).setData(uri(uid, id))
                .putExtra("uid", uid).putExtra("announcement_id", id)
        ).getPendingIntent(0, PendingIntent.FLAG_IMMUTABLE)
        val push = channel == PUSH
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_book)
            .setContentTitle(if (push) "New teacher announcement" else "Announcement reminder")
            .setContentText("Tap to open the announcement.")
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(true)
        if (!push) {
            val intent = Intent(context, AnnouncementReminderReceiver::class.java)
                .setAction(SNOOZE_ACTION).setData(uri(uid, id))
                .putExtra("uid", uid).putExtra("announcement_id", id)
            val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null, "Snooze 10 min", pending).build())
        }
        context.getSystemService(NotificationManager::class.java)
            .notify("$channel:$uid:$id", NOTIFICATION_ID, builder.build())
    }

    fun cancelVisible(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.id == NOTIFICATION_ID &&
            (it.tag?.startsWith("$PUSH:") == true || it.tag?.startsWith("$REMINDER:") == true)
        }.forEach { manager.cancel(it.tag, it.id) }
    }
}

class AnnouncementReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED)) {
            AnnouncementNotifications.restore(context)
            return
        }
        val uid = intent.getStringExtra("uid") ?: return
        val id = intent.getStringExtra("announcement_id") ?: return
        if (intent.action == AnnouncementNotifications.SNOOZE_ACTION) {
            AnnouncementNotifications.snoozeReminder(context, uid, id)
        } else {
            AnnouncementNotifications.remind(context, uid, id)
        }
    }
}
