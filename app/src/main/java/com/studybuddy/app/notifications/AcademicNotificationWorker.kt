package com.studybuddy.app.notifications

import android.app.PendingIntent
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Source
import com.studybuddy.app.school.courseworkLink
import com.studybuddy.app.school.courseworkProgress
import com.studybuddy.app.school.setCourseworkDone
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal const val ACADEMIC_REPLY = "com.studybuddy.app.REPLY_TO_ANNOUNCEMENT"
internal const val ACADEMIC_REMIND = "com.studybuddy.app.REMIND_COURSEWORK"
internal const val ACADEMIC_DONE = "com.studybuddy.app.COMPLETE_COURSEWORK"
private const val REPLY_INPUT = "announcement_reply"
private const val ENRICH = "load_announcement"
private const val CONVERSATION = "load_announcement_conversation"
private val recordId = Regex("[A-Za-z0-9_-]{1,150}")
private val requestIdPattern = Regex("[a-f0-9-]{36}")

internal fun academicAction(context: Context, action: String, label: String, uid: String, inboxId: String): NotificationCompat.Action {
    val data = Uri.Builder().scheme("studybuddy").authority("academic-action").appendPath(uid).appendPath(inboxId)
    if (action == ACADEMIC_REPLY) {
        data.appendPath(UUID.nameUUIDFromBytes("$uid/$inboxId/android-reply".toByteArray(Charsets.UTF_8)).toString())
    }
    val intent = Intent(context, AcademicNotificationReceiver::class.java).setAction(action).setData(data.build())
    val mutability = if (action != ACADEMIC_REPLY) PendingIntent.FLAG_IMMUTABLE
        else if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
    val pending = PendingIntent.getBroadcast(context, 0, intent, mutability or PendingIntent.FLAG_UPDATE_CURRENT)
    return NotificationCompat.Action.Builder(0, label, pending).apply {
        if (action == ACADEMIC_REPLY) {
            addRemoteInput(RemoteInput.Builder(REPLY_INPUT).setLabel("Reply to teacher").build())
            setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
        }
    }.build()
}

class AcademicNotificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action !in setOf(ACADEMIC_REPLY, ACADEMIC_REMIND, ACADEMIC_DONE)) return
        val uri = intent.data?.takeIf { it.scheme == "studybuddy" && it.authority == "academic-action" } ?: return
        val parts = uri.pathSegments
        if (parts.size != (if (action == ACADEMIC_REPLY) 3 else 2)) return
        val uid = parts[0]
        val inboxId = parts[1]
        if (!recordId.matches(uid) || !recordId.matches(inboxId)) return
        val requestId = parts.getOrNull(2).orEmpty()
        val body = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(REPLY_INPUT)?.toString()?.trim().orEmpty()
        if (action == ACADEMIC_REPLY && (!requestIdPattern.matches(requestId) || body.length !in 1..500)) {
            AnnouncementNotifications.actionFeedback(context, uid, inboxId, "Reply must contain 1–500 characters.")
            return
        }
        val result = goAsync()
        try {
            enqueueAcademicWork(context, action, uid, inboxId, requestId, body).result
                .addListener({ result.finish() }, Executor { it.run() })
        } catch (_: IllegalStateException) {
            result.finish()
        }
    }
}

internal fun loadAcademicNotification(context: Context, uid: String, inboxId: String, conversation: Boolean = false) {
    enqueueAcademicWork(context, if (conversation) CONVERSATION else ENRICH, uid, inboxId)
}

private fun enqueueAcademicWork(
    context: Context, action: String, uid: String, inboxId: String, requestId: String = "", body: String = "",
): androidx.work.Operation {
    val work = OneTimeWorkRequestBuilder<AcademicNotificationWorker>()
        .setInputData(workDataOf("action" to action, "uid" to uid, "inbox" to inboxId, "request" to requestId, "body" to body))
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .apply { if (action == ENRICH) setInitialDelay(750, TimeUnit.MILLISECONDS) }
        .build()
    return WorkManager.getInstance(context).enqueueUniqueWork("$action/$uid/$inboxId/$requestId", ExistingWorkPolicy.KEEP, work)
}

internal enum class ReplySubmission { SAVED, ALREADY_REPLIED, INVALID }

internal fun submitAnnouncementReply(uid: String, item: Announcement, requestId: String, body: String): com.google.android.gms.tasks.Task<ReplySubmission> {
    val teacher = item.teacherUid
    val originalId = item.originalAnnouncementId()
    if (teacher == null || originalId == null || !recordId.matches(teacher) || !recordId.matches(originalId) ||
        !requestIdPattern.matches(requestId) || body.isBlank() || body.length > 500 ||
        FirebaseConnection.auth().currentUser?.uid != uid) return Tasks.forResult(ReplySubmission.INVALID)
    val reference = userDocument(teacher).collection("announcementReplies").document("$uid~$originalId~$requestId")
    return reference.firestore.runTransaction { transaction ->
        val previous = transaction.get(reference)
        if (previous.exists()) return@runTransaction if (previous.getString("body") == body) ReplySubmission.SAVED
            else ReplySubmission.ALREADY_REPLIED
        transaction.set(reference, mapOf(
            "studentUid" to uid, "announcementId" to originalId, "requestId" to requestId,
            "body" to body, "createdAt" to FieldValue.serverTimestamp(),
        ))
        ReplySubmission.SAVED
    }
}

class AcademicNotificationWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val uid = inputData.getString("uid") ?: return Result.failure()
        val inboxId = inputData.getString("inbox") ?: return Result.failure()
        val action = inputData.getString("action") ?: return Result.failure()
        val context = applicationContext
        if (!recordId.matches(uid) || !recordId.matches(inboxId) || !FirebaseConnection.initialize(context)) return Result.failure()
        if (action == ENRICH && !AnnouncementNotifications.hasActivePush(context, uid, inboxId)) return Result.success()

        return try {
            // Auth can restore its encrypted cache after a cold background process starts.
            val deadline = android.os.SystemClock.elapsedRealtime() + 2500
            while (FirebaseConnection.auth().currentUser == null && android.os.SystemClock.elapsedRealtime() < deadline) Thread.sleep(50)
            if (FirebaseConnection.auth().currentUser?.uid != uid) return Result.failure()
            val record = Tasks.await(userDocument(uid).collection("inbox").document(inboxId).get(Source.SERVER), 12, TimeUnit.SECONDS)
            val item = record.toAnnouncement() ?: return Result.failure()
            if (FirebaseConnection.auth().currentUser?.uid != uid) return Result.failure()
            when (action) {
                ENRICH, CONVERSATION -> {
                    if (item.threadId != null) {
                        val history = Tasks.await(loadAnnouncementConversation(uid, item), 15, TimeUnit.SECONDS)
                        AnnouncementNotifications.showConversation(context, uid, item, history)
                    } else if (action == ENRICH) {
                        val work = try {
                            Tasks.await(loadNotificationCoursework(item), 8, TimeUnit.SECONDS)
                        } catch (_: ExecutionException) {
                            null
                        } catch (_: TimeoutException) {
                            null
                        }
                        AnnouncementNotifications.enrichPush(context, uid, item, work)
                    }
                }
                ACADEMIC_REPLY -> {
                    val body = inputData.getString("body").orEmpty().trim()
                    val requestId = inputData.getString("request").orEmpty()
                    val result = Tasks.await(submitAnnouncementReply(uid, item, requestId, body), 12, TimeUnit.SECONDS)
                    val message = when (result) {
                        ReplySubmission.SAVED -> "Reply sent."
                        ReplySubmission.ALREADY_REPLIED -> "A reply was already sent from this notification."
                        ReplySubmission.INVALID -> "This reply couldn't be sent. Open the announcement in StudyBuddy."
                    }
                    AnnouncementNotifications.actionFeedback(context, uid, inboxId, message)
                    if (result == ReplySubmission.INVALID) return Result.failure()
                    if (result == ReplySubmission.SAVED && item.threadId != null) {
                        try {
                            val history = Tasks.await(loadAnnouncementConversation(uid, item), 15, TimeUnit.SECONDS)
                            AnnouncementNotifications.showConversation(context, uid, item, history, silent = true)
                        } catch (_: ExecutionException) {
                            // The reply is already saved when its optional notification refresh fails.
                        } catch (_: TimeoutException) {
                            // Leave the current notification visible and keep the saved reply.
                        }
                    }
                }
                ACADEMIC_REMIND, ACADEMIC_DONE -> {
                    val task = item.courseworkLink() ?: return Result.failure()
                    if (action == ACADEMIC_DONE) {
                        Tasks.await(setCourseworkDone(uid, task, true), 12, TimeUnit.SECONDS)
                        AnnouncementNotifications.completeCoursework(context, uid, task, inboxId)
                    } else {
                        val coursework = Tasks.await(userDocument(task.teacherUid).collection("coursework").document(task.id)
                            .get(Source.SERVER), 12, TimeUnit.SECONDS)
                        if (!coursework.exists()) return Result.failure()
                        val progress = Tasks.await(courseworkProgress(uid, task.teacherUid).document(task.id).get(Source.SERVER), 12, TimeUnit.SECONDS)
                        if (progress.getBoolean("done") == true) {
                            AnnouncementNotifications.actionFeedback(context, uid, inboxId, "This task is already done.")
                            return Result.success()
                        }
                        AnnouncementNotifications.scheduleCourseworkReminder(context, uid, task, inboxId,
                            System.currentTimeMillis() + 10 * 60_000L)
                        AnnouncementNotifications.actionFeedback(context, uid, inboxId, "Reminder set for about 10 minutes.")
                    }
                }
                else -> return Result.failure()
            }
            Result.success()
        } catch (error: ExecutionException) {
            val code = (error.cause as? FirebaseFirestoreException)?.code
            if (action == ACADEMIC_REPLY && code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                AnnouncementNotifications.actionFeedback(context, uid, inboxId, "Firestore denied this reply. Check access in StudyBuddy.")
                return Result.failure()
            }
            handleFailure(action, uid, inboxId, code in setOf(FirebaseFirestoreException.Code.PERMISSION_DENIED,
                FirebaseFirestoreException.Code.UNAUTHENTICATED, FirebaseFirestoreException.Code.INVALID_ARGUMENT))
        } catch (_: TimeoutException) {
            handleFailure(action, uid, inboxId, permanent = false)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            Result.retry()
        } catch (_: SecurityException) {
            handleFailure(action, uid, inboxId, permanent = true)
        }
    }

    private fun handleFailure(action: String, uid: String, inboxId: String, permanent: Boolean): Result {
        if (!permanent && runAttemptCount < 4) return Result.retry()
        if (action != ENRICH && action != CONVERSATION) AnnouncementNotifications.actionFeedback(applicationContext, uid, inboxId, "Couldn't finish this action. Open StudyBuddy to try again.")
        return Result.failure()
    }
}
