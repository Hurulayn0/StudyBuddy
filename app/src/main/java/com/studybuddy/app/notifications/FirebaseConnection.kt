package com.studybuddy.app.notifications

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.studybuddy.app.BuildConfig

object FirebaseConnection {
    @Volatile private var configured = false

    @Synchronized
    fun initialize(context: Context): Boolean {
        AnnouncementNotifications.createChannels(context)
        return runCatching {
            if (BuildConfig.USE_FIREBASE_EMULATORS) {
                if (!configured) {
                    val app = FirebaseApp.getApps(context).firstOrNull { it.name == "studybuddy-emulator" }
                        ?: FirebaseApp.initializeApp(context, FirebaseOptions.Builder()
                            .setProjectId("demo-studybuddy")
                            .setApplicationId("1:123456789:android:1234567890abcdef")
                            .setApiKey("demo-studybuddy").build(), "studybuddy-emulator")
                    FirebaseAuth.getInstance(app).useEmulator("10.0.2.2", BuildConfig.FIREBASE_AUTH_EMULATOR_PORT)
                    FirebaseFirestore.getInstance(app).useEmulator("10.0.2.2", BuildConfig.FIRESTORE_EMULATOR_PORT)
                    configured = true
                }
                return@runCatching true
            }
            FirebaseApp.getApps(context).isNotEmpty() || FirebaseApp.initializeApp(context) != null
        }.getOrDefault(false)
    }

    fun auth(): FirebaseAuth = if (BuildConfig.USE_FIREBASE_EMULATORS)
        FirebaseAuth.getInstance(FirebaseApp.getInstance("studybuddy-emulator")) else FirebaseAuth.getInstance()

    fun firestore(): FirebaseFirestore = if (BuildConfig.USE_FIREBASE_EMULATORS)
        FirebaseFirestore.getInstance(FirebaseApp.getInstance("studybuddy-emulator")) else FirebaseFirestore.getInstance()
}
