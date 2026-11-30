package com.studybuddy.app.notifications

import android.content.Context
import androidx.work.*
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.studybuddy.app.BuildConfig
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

internal fun requestInstantAnnouncement(uid: String, id: String) {
    if (BuildConfig.USE_FIREBASE_EMULATORS) return
    val work = OneTimeWorkRequestBuilder<InstantAnnouncementWorker>()
        .setInputData(workDataOf("uid" to uid, "id" to id))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .apply { if (android.os.Build.VERSION.SDK_INT >= 31) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST) }
        .build()
    WorkManager.getInstance(FirebaseApp.getInstance().applicationContext)
        .enqueueUniqueWork("instant-announcement-$uid-$id", ExistingWorkPolicy.KEEP, work)
}

class InstantAnnouncementWorker(context: Context, parameters: WorkerParameters) : Worker(context, parameters) {
    override fun doWork(): Result {
        if (BuildConfig.USE_FIREBASE_EMULATORS) return Result.success()
        val uid = inputData.getString("uid") ?: return Result.failure()
        val id = inputData.getString("id")?.takeIf { it.matches(Regex("[A-Za-z0-9]{20}")) } ?: return Result.failure()
        if (!FirebaseConnection.initialize(applicationContext)) return Result.success()
        val user = FirebaseConnection.auth().currentUser?.takeIf { it.uid == uid } ?: return Result.success()
        var connection: HttpURLConnection? = null
        return try {
            val token = Tasks.await(user.getIdToken(false), 15, TimeUnit.SECONDS).token ?: return Result.success()
            connection = URL("https://studybuddy-notifications.studybuddy-nazli-21ca52f0.workers.dev/v1/announcements/$id/deliver")
                .openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10000
            connection.readTimeout = 20000
            connection.setRequestProperty("Authorization", "Bearer $token")
            val status = connection.responseCode
            if ((status >= 500 || status == 429) && runAttemptCount < 2) Result.retry() else Result.success()
        } catch (_: Exception) {
            if (runAttemptCount < 2) Result.retry() else Result.success()
        } finally {
            connection?.disconnect()
        }
    }
}
