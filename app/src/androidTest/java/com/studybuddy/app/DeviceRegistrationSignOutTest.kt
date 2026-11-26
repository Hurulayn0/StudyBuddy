package com.studybuddy.app

import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.studybuddy.app.notifications.DeviceRegistration
import com.studybuddy.app.notifications.FirebaseConnection
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class DeviceRegistrationSignOutTest {
    @Test fun offlineTimeoutIsPendingAndCompletionIsReportedOnlyOnce() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val auth = FirebaseConnection.auth()
        val firestore = FirebaseConnection.firestore()
        Tasks.await(auth.signInWithEmailAndPassword("student-device@example.test", "DeviceTest123!"), 15, TimeUnit.SECONDS)
        Tasks.await(firestore.disableNetwork(), 10, TimeUnit.SECONDS)
        val pending = AtomicInteger()
        val completed = AtomicInteger()
        try {
            instrumentation.runOnMainSync {
                DeviceRegistration.signOut(context, auth, onPending = { pending.incrementAndGet() }) {
                    assertTrue(it)
                    completed.incrementAndGet()
                }
            }
            val deadline = android.os.SystemClock.elapsedRealtime() + 12_000
            while (pending.get() == 0 && android.os.SystemClock.elapsedRealtime() < deadline) android.os.SystemClock.sleep(100)
            assertEquals(1, pending.get())
            assertEquals(0, completed.get())
            assertNotNull(auth.currentUser)
            Tasks.await(firestore.enableNetwork(), 10, TimeUnit.SECONDS)
            val completionDeadline = android.os.SystemClock.elapsedRealtime() + 15_000
            while (completed.get() == 0 && android.os.SystemClock.elapsedRealtime() < completionDeadline) android.os.SystemClock.sleep(100)
            assertEquals(1, completed.get())
            assertNull(auth.currentUser)
            android.os.SystemClock.sleep(500)
            assertEquals(1, completed.get())
        } finally {
            Tasks.await(firestore.enableNetwork(), 10, TimeUnit.SECONDS)
        }
    }
}