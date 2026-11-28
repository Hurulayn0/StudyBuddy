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
import android.media.AudioAttributes
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import com.studybuddy.app.R
import com.studybuddy.app.school.CourseworkLink
import com.studybuddy.app.school.courseworkLink

internal object AnnouncementNotifications {
    private const val PUSH = "teacher_announcements"
    private const val PREVIOUS_PUSH = "teacher_announcements_v2"
    private const val MIGRATED_PUSH = "teacher_announcements_v3"
    private const val REMINDER = "announcement_reminders"
    private const val ALERT_REMINDER = "announcement_reminders_v2"
    private const val NOTIFICATION_ID = 9500
    const val SNOOZE_ACTION = "com.studybuddy.app.SNOOZE_ANNOUNCEMENT"
    private const val DEDUP_WINDOW = 2 * 24 * 60 * 60 * 1000L
    private val idPattern = Regex("[A-Za-z0-9_-]{1,150}")

    fun createChannels(context: Context) {
        pushChannel(context.getSystemService(NotificationManager::class.java))
        reminderChannel(context.getSystemService(NotificationManager::class.java))
    }

    internal fun reminderChannel(manager: NotificationManager): String {
        if (manager.getNotificationChannel(ALERT_REMINDER) != null) return ALERT_REMINDER
        val old = manager.getNotificationChannel(REMINDER)
        // Upgrade our former default, while preserving explicit user choices and blocked channels.
        if (old != null && (Build.VERSION.SDK_INT < 30 || old.importance == NotificationManager.IMPORTANCE_NONE ||
            old.hasUserSetImportance() || old.hasUserSetSound())) return REMINDER
        manager.createNotificationChannel(NotificationChannel(ALERT_REMINDER, "Personal announcement reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            setSound(Settings.System.DEFAULT_NOTIFICATION_URI, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
            enableVibration(true)
        })
        return ALERT_REMINDER
    }

    internal fun exactAlarmsAllowed(context: Context): Boolean = Build.VERSION.SDK_INT < 31 ||
        context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    private fun pushChannel(manager: NotificationManager): String {
        if (manager.getNotificationChannel(MIGRATED_PUSH) != null) return MIGRATED_PUSH
        val existing = manager.getNotificationChannel(PREVIOUS_PUSH) ?: manager.getNotificationChannel(PUSH)
        val channelId = if (existing == null) {
            PUSH
        } else if (Build.VERSION.SDK_INT >= 30 &&
            existing.importance != NotificationManager.IMPORTANCE_NONE &&
            (existing.importance < NotificationManager.IMPORTANCE_HIGH || existing.sound == null) &&
            !existing.hasUserSetImportance() && !existing.hasUserSetSound() &&
            (existing.sound == null || existing.sound == Settings.System.DEFAULT_NOTIFICATION_URI)
        ) {
            // Migrate only a legacy default. Keep channels whose sound or importance the user chose.
            MIGRATED_PUSH
        } else {
            return existing.id
        }
        manager.createNotificationChannel(
            NotificationChannel(channelId, "Teacher announcements", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(Settings.System.DEFAULT_NOTIFICATION_URI, AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION).build())
                enableVibration(true)
            }
        )
        return channelId
    }

    fun teacherChannel(context: Context): NotificationChannel {
        val manager = context.getSystemService(NotificationManager::class.java)
        return manager.getNotificationChannel(pushChannel(manager))
    }

    fun canNotify(context: Context): Boolean =
        context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
            (Build.VERSION.SDK_INT < 33 ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    @Synchronized
    fun receive(context: Context, uid: String, id: String) {
        if (!authorized(uid, id) || !canNotify(context)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = pushChannel(manager)
        if (manager.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE) return
        val prefs = context.getSharedPreferences("announcement_push_receipts", Context.MODE_PRIVATE)
        val key = "$uid/$id"
        val now = System.currentTimeMillis()
        val previous = prefs.getLong(key, 0L)
        if ((previous != 0L && now - previous <= DEDUP_WINDOW) || hasActivePush(context, uid, id)) return
        try {
            show(context, uid, id, channel)
        } catch (_: SecurityException) {
            return
        }
        val update = prefs.edit()
        prefs.all.forEach { (entry, timestamp) ->
            if (timestamp is Long && now - timestamp > DEDUP_WINDOW) update.remove(entry)
        }
        update.putLong(key, now).apply()
        runCatching { loadAcademicNotification(context, uid, id) }
    }

    private fun reminderIntent(context: Context, uid: String, id: String): PendingIntent {
        val intent = Intent(context, AnnouncementReminderReceiver::class.java)
            .setData(uri(uid, id)).putExtra("uid", uid).putExtra("announcement_id", id)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    internal fun reminders(context: Context) = context.getSharedPreferences("scheduled_announcements", Context.MODE_PRIVATE)

    @Synchronized
    fun scheduleCourseworkReminder(context: Context, uid: String, task: CourseworkLink, inboxId: String, at: Long): Boolean {
        if (inboxId != task.reminderId) cancelReminder(context, uid, inboxId)
        reminders(context).edit().putString("target:${uri(uid, task.reminderId)}", inboxId).commit()
        return schedule(context, uid, task.reminderId, at)
    }

    fun scheduledAt(context: Context, uid: String, id: String): Long =
        reminders(context).getLong(uri(uid, id).toString(), 0)

    @Synchronized
    fun cancelReminder(context: Context, uid: String, id: String) {
        val key = uri(uid, id).toString()
        reminders(context).edit().remove(key).remove("target:$key").commit()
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
        val target = reminders(context).getString("target:$key", id) ?: id
        if (authorized(uid, target) && canNotify(context)) show(context, uid, id, reminderChannel(context.getSystemService(NotificationManager::class.java)), openId = target)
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

    private fun activePush(context: Context, uid: String, id: String) =
        context.getSystemService(NotificationManager::class.java).activeNotifications
            .firstOrNull { it.tag == "$PUSH:$uid:$id" && it.id == NOTIFICATION_ID }

    fun hasActivePush(context: Context, uid: String, id: String): Boolean = activePush(context, uid, id) != null

    @Synchronized
    fun enrichPush(context: Context, uid: String, item: Announcement) {
        val active = activePush(context, uid, item.id) ?: return
        if (!authorized(uid, item.id) || !canNotify(context)) return
        show(context, uid, item.id, active.notification.channelId, item)
    }

    @Synchronized
    fun actionFeedback(context: Context, uid: String, id: String, message: String) {
        val active = activePush(context, uid, id) ?: return
        if (!authorized(uid, id) || !canNotify(context)) return
        val builder = Notification.Builder.recoverBuilder(context, active.notification)
            .setContentText(message).setOnlyAlertOnce(true)
        runCatching { context.getSystemService(NotificationManager::class.java).notify(active.tag, active.id, builder.build()) }
    }

    private fun show(context: Context, uid: String, id: String, channel: String, item: Announcement? = null, openId: String = id) {
        val open = android.app.TaskStackBuilder.create(context).addNextIntentWithParentStack(
            Intent(context, PushInboxActivity::class.java).setData(uri(uid, openId))
                .putExtra("uid", uid).putExtra("announcement_id", openId)
        ).getPendingIntent(0, PendingIntent.FLAG_IMMUTABLE)
        val push = channel != REMINDER && channel != ALERT_REMINDER
        val description = item?.body?.take(500) ?: "Tap to open the announcement."
        val builder = Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification_book)
            .setContentTitle(item?.title ?: if (push) "New teacher announcement" else "Announcement reminder")
            .setContentText(description)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setContentIntent(open).setAutoCancel(true).setOnlyAlertOnce(push)
        if (push) {
            builder.setCategory(Notification.CATEGORY_MESSAGE)
            val image = item?.imageJpeg?.let(::decodeAnnouncementImage)
            builder.setStyle(if (image == null) Notification.BigTextStyle().bigText(description)
                else Notification.BigPictureStyle().bigPicture(image).setSummaryText(description))
            builder.addAction(academicAction(context, ACADEMIC_REPLY, "Reply", uid, id))
            if (item?.courseworkLink() != null) {
                // Android shows three buttons. The content tap opens this exact task.
                builder.setSubText("Tap to open task")
                builder.addAction(academicAction(context, ACADEMIC_REMIND, "Remind Me", uid, id))
                builder.addAction(academicAction(context, ACADEMIC_DONE, "Mark as Done", uid, id))
            }
        } else {
            val intent = Intent(context, AnnouncementReminderReceiver::class.java)
                .setAction(SNOOZE_ACTION).setData(uri(uid, id))
                .putExtra("uid", uid).putExtra("announcement_id", id)
            val pending = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(null, "Snooze 10 min", pending).build())
        }
        context.getSystemService(NotificationManager::class.java)
            .let { manager ->
                if (item == null || hasActivePush(context, uid, id)) {
                    manager.notify("${if (push) PUSH else REMINDER}:$uid:$id", NOTIFICATION_ID, builder.build())
                }
            }
    }

    fun cancelVisible(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.activeNotifications.filter { it.id == NOTIFICATION_ID &&
            (it.tag?.startsWith("$PUSH:") == true || it.tag?.startsWith("$REMINDER:") == true)
        }.forEach { manager.cancel(it.tag, it.id) }
    }
}

@Composable
internal fun TeacherAnnouncementPermission() {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(context) {
        if (Build.VERSION.SDK_INT < 33 || AnnouncementNotifications.canNotify(context)) return@LaunchedEffect
        val preferences = context.getSharedPreferences("announcement_notification_settings", Context.MODE_PRIVATE)
        if (!preferences.getBoolean("permission_requested", false)) {
            preferences.edit().putBoolean("permission_requested", true).apply()
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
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
