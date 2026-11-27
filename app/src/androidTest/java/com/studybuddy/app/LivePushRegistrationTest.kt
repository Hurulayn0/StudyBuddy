package com.studybuddy.app

import android.Manifest
import android.os.Build
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.messaging.FirebaseMessaging
import com.studybuddy.app.notifications.DeviceRegistration
import com.studybuddy.app.notifications.FirebaseConnection
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Explicitly opt-in; credentials are supplied through a temporary app-private file, never logged. */
class LivePushRegistrationTest {
    @Test fun prepareOrCleanUpIsolatedLiveAccount() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(!BuildConfig.USE_FIREBASE_EMULATORS && args.getString("liveTransport") == "true")
        val context = instrumentation.targetContext
        assertEquals("studybuddy-78253", FirebaseConnection.firestore().app.options.projectId)
        val directory = checkNotNull(context.getExternalFilesDir("verification-private"))
        val configFile = File(directory, "live-config.json")
        val config = JSONObject(configFile.readText())
        val auth = FirebaseConnection.auth()
        // A fresh instrumentation process may still be restoring the encrypted Auth cache.
        instrumentation.waitForIdleSync()
        android.os.SystemClock.sleep(1500)
        val previous = auth.currentUser?.uid
        if (config.optBoolean("clearPreviousDemoSession") && previous != null &&
            previous != config.getString("uid") &&
            previous.matches(Regex("sbdual_[a-f0-9]{16}_(teacher|student|otherStudent)"))) {
            instrumentation.runOnMainSync { auth.signOut() }
            android.os.SystemClock.sleep(1500)
        }
        if (args.getString("livePhase") == "cleanup") {
            val done = CountDownLatch(1)
            if (auth.currentUser?.uid == config.getString("uid")) {
                instrumentation.runOnMainSync { DeviceRegistration.signOut(context, auth) { done.countDown() } }
                done.await(15, TimeUnit.SECONDS)
                // The host also removes only the isolated test documents and account.
                instrumentation.runOnMainSync { auth.signOut() }
            }
            instrumentation.waitForIdleSync()
            android.os.SystemClock.sleep(1500)
            assertNull("Isolated session must be signed out", auth.currentUser)
            File(directory, "registration.json").delete()
            configFile.delete()
            return
        }
        assertTrue("Use a disposable signed-out test emulator", auth.currentUser == null ||
            auth.currentUser?.uid == config.getString("uid"))
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        Tasks.await(auth.signInWithEmailAndPassword(config.getString("email"), config.getString("password")), 30, TimeUnit.SECONDS)
        assertEquals(config.getString("uid"), auth.currentUser?.uid)
        com.studybuddy.app.notifications.AnnouncementNotifications.cancelVisible(context)
        val token = Tasks.await(FirebaseMessaging.getInstance().token, 60, TimeUnit.SECONDS)
        assertTrue(token.isNotBlank())
        ActivityScenario.launch(MainActivity::class.java).use {
            instrumentation.runOnMainSync { DeviceRegistration.refresh(context, config.getString("uid")) }
            android.os.SystemClock.sleep(1500)
        }
        File(directory, "registration.json").writeText(JSONObject()
            .put("uid", auth.currentUser!!.uid).put("token", token).toString())
        println("StudyBuddy live registration prepared; credentials and registration token were not logged")
    }
}