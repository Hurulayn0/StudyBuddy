package com.studybuddy.app.notifications

import android.content.Context
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.messaging.FirebaseMessaging
import java.io.File
import java.util.UUID

internal object DeviceRegistration {
    private var signingOut = false
    private var generation = 0

    @Synchronized
    private fun deviceId(context: Context): String {
        val file = File(context.noBackupFilesDir, "announcement-device-id")
        if (file.exists()) return file.readText()
        return UUID.randomUUID().toString().also { file.writeText(it) }
    }

    fun refresh(context: Context, uid: String) {
        val request = ++generation
        FirebaseMessaging.getInstance().token.addOnSuccessListener { token ->
            if (request == generation) register(context, uid, token)
        }
    }

    fun tokenChanged(context: Context, token: String) {
        if (com.studybuddy.app.BuildConfig.USE_FIREBASE_EMULATORS) return
        // FirebaseMessagingService callbacks run on a worker thread.
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            generation++
            val uid = FirebaseConnection.auth().currentUser?.uid ?: return@post
            register(context, uid, token)
        }
    }

    private fun register(context: Context, uid: String, token: String) {
        if (signingOut || FirebaseConnection.auth().currentUser?.uid != uid) return
        userDocument(uid).collection("devices").document(deviceId(context))
            .set(mapOf("token" to token, "updatedAt" to FieldValue.serverTimestamp()))
    }

    fun signOut(context: Context, auth: FirebaseAuth, onPending: () -> Unit = {}, result: (Boolean) -> Unit) {
        if (signingOut) { onPending(); return }
        val uid = auth.currentUser?.uid ?: return result(true)
        signingOut = true
        generation++
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val timeout = Runnable { onPending() }
        handler.postDelayed(timeout, 8000)
        userDocument(uid).collection("devices").document(deviceId(context)).delete()
            .addOnCompleteListener { task ->
                handler.removeCallbacks(timeout)
                signingOut = false
                if (task.isSuccessful && auth.currentUser?.uid == uid) {
                    auth.signOut()
                    AnnouncementNotifications.cancelVisible(context)
                }
                result(task.isSuccessful)
            }
    }
}
