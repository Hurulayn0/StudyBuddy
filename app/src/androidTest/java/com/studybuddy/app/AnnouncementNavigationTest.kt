package com.studybuddy.app

import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.FirebaseConnection
import java.io.File
import org.junit.Assert.assertNotNull
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

class AnnouncementNavigationTest {

    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenarioRule = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("navigationInbox") != null &&
            InstrumentationRegistry.getArguments().getString("navigationExpected") != null
    }

    @Test fun systemNotificationPendingIntentOpensLinkedRecordOrUnavailableMessage() {
        val args = InstrumentationRegistry.getArguments()
        val id = args.getString("navigationInbox")
        val expected = args.getString("navigationExpected")
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS && id != null && expected != null)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (args.getString("navigationLogin") == "true") {
            com.google.android.gms.tasks.Tasks.await(FirebaseConnection.auth().signInWithEmailAndPassword(
                "student-device@example.test", "DeviceTest123!"), 15, java.util.concurrent.TimeUnit.SECONDS)
        }
        val uid = checkNotNull(FirebaseConnection.auth().currentUser).uid
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        AnnouncementNotifications.cancelVisible(context)
        context.getSharedPreferences("announcement_push_receipts", 0).edit().remove("$uid/$id").commit()
        AnnouncementNotifications.receive(context, uid, checkNotNull(id))
        val deadline = SystemClock.elapsedRealtime() + 15_000
        var action = manager.activeNotifications.firstOrNull { it.tag == "teacher_announcements:$uid:$id" }?.notification?.contentIntent
        while (action == null && SystemClock.elapsedRealtime() < deadline) {
            SystemClock.sleep(100)
            action = manager.activeNotifications.firstOrNull { it.tag == "teacher_announcements:$uid:$id" }?.notification?.contentIntent
        }
        assertNotNull("System notification should have a content intent", action)
        // Exercise the actual PendingIntent registered with Android. Physical shade tapping is a separate UI check.
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Sign out").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        SystemClock.sleep(300)
        compose.runOnUiThread { action!!.send() }
        compose.waitUntil(20_000) { compose.onAllNodesWithText(checkNotNull(expected)).fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        SystemClock.sleep(300)
        instrumentation.uiAutomation.takeScreenshot()?.let { bitmap ->
            File(context.getExternalFilesDir("verification"), "linked-$id.png").outputStream().use {
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            }
            bitmap.recycle()
        }
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Sign out").fetchSemanticsNodes().isNotEmpty() }
    }
}