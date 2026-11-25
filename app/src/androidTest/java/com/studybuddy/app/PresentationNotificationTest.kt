package com.studybuddy.app

import android.app.NotificationManager
import android.os.Build
import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.PresentationDemo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class PresentationNotificationTest {
    @Test fun postPresentationStylesToSystemPanel() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        try {
            for (style in PresentationDemo.styles) {
                if (style == "Call style" && Build.VERSION.SDK_INT < 31) continue
                val result = PresentationDemo.show(context, style)
                if (style == "Call style" && result == "Android requires an eligible call session for this demo.") continue
                assertEquals("$style demo posted.", result)
                SystemClock.sleep(1250)
                val notification = manager.activeNotifications.firstOrNull { it.id == PresentationDemo.ID }
                assertNotNull(style, notification)
                if (style != "Call style") assertEquals("$style demo",
                    notification!!.notification.extras.getCharSequence("android.title").toString())
            }
        } finally { manager.cancel(PresentationDemo.ID) }
    }
}
