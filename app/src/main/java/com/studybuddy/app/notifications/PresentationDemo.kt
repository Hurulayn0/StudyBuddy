package com.studybuddy.app.notifications

import android.app.*
import android.content.*
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Build
import android.widget.RemoteViews
import com.studybuddy.app.MainActivity
import com.studybuddy.app.R

internal object PresentationDemo {
    val styles = listOf("Basic", "Big picture", "Direct reply", "Custom layout", "Progress", "Media style", "Call style")
    private const val CHANNEL = "presentation_demo"
    const val ID = 18042

    fun show(context: Context, style: String): String {
        if (!AnnouncementNotifications.canNotify(context)) return "Allow notifications first."
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Presentation demos", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(CHANNEL).importance == NotificationManager.IMPORTANCE_NONE) return "Enable the presentation demo channel."
        val open = PendingIntent.getActivity(context, ID, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val builder = Notification.Builder(context, CHANNEL).setSmallIcon(R.drawable.ic_notification_book)
            .setContentTitle("$style demo").setContentText("StudyBuddy presentation").setContentIntent(open).setAutoCancel(true)
        fun action(name: String, mutable: Boolean = false): PendingIntent {
            val flags = if (mutable && Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else if (mutable) 0 else PendingIntent.FLAG_IMMUTABLE
            return PendingIntent.getBroadcast(context, ID, Intent(context, DemoActionReceiver::class.java).setAction(name), flags)
        }
        when (style) {
            "Big picture" -> {
                val image = Bitmap.createBitmap(640, 240, Bitmap.Config.ARGB_8888)
                Canvas(image).apply {
                    drawColor(Color.rgb(232, 224, 255))
                    drawText("Study session", 40f, 125f, Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 56f })
                }
                builder.setStyle(Notification.BigPictureStyle().bigPicture(image))
            }
            "Direct reply" -> builder.addAction(Notification.Action.Builder(null, "Add study note", action("reply", true))
                .addRemoteInput(RemoteInput.Builder("note").setLabel("Demo note").build()).build())
            "Custom layout" -> builder.setCustomContentView(RemoteViews(context.packageName, R.layout.demo_notification))
                .setStyle(Notification.DecoratedCustomViewStyle())
            "Progress" -> builder.setContentText("Sample study goal · 3 of 5 chapters").setProgress(5, 3, false)
            "Media style" -> builder.setStyle(Notification.MediaStyle()).setContentText("Audio lesson layout demo · no playback")
            "Call style" -> {
                if (Build.VERSION.SDK_INT < 31) return "CallStyle requires Android 12 or later."
                val tutor = Person.Builder().setName("Simulated tutor call").build()
                builder.setStyle(Notification.CallStyle.forIncomingCall(tutor, action("decline"), action("answer")))
            }
        }
        try {
            manager.notify(ID, builder.build())
        } catch (error: IllegalArgumentException) {
            if (style != "Call style") throw error
            return "Android requires an eligible call session for this demo."
        }
        return "$style demo posted."
    }
}

class DemoActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (intent.action != "reply") {
            manager.cancel(PresentationDemo.ID)
            return
        }
        val note = RemoteInput.getResultsFromIntent(intent)?.getCharSequence("note") ?: return
        if (AnnouncementNotifications.canNotify(context)) {
            manager.notify(PresentationDemo.ID, Notification.Builder(context, "presentation_demo")
                .setSmallIcon(R.drawable.ic_notification_book).setContentTitle("Demo reply received")
                .setContentText(note.take(160)).setTimeoutAfter(60_000).build())
        }
    }
}
