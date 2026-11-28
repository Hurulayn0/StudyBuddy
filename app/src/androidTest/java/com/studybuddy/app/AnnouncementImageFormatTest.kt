package com.studybuddy.app

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.net.Uri
import android.provider.MediaStore
import android.util.Base64
import androidx.test.platform.app.InstrumentationRegistry
import com.studybuddy.app.notifications.decodeAnnouncementImage
import com.studybuddy.app.notifications.readAnnouncementImage
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class AnnouncementImageFormatTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    @Test fun jpegPngTransparencyContentUriAndBoundedCompression() {
        for (png in listOf(false, true)) {
            val uri = checkNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, if (png) "critical-transparent.png" else "critical-photo.jpg")
                put(MediaStore.MediaColumns.MIME_TYPE, if (png) "image/png" else "image/jpeg")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/StudyBuddyTest/")
            }))
            val source = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
            if (png) Canvas(source).drawRect(200f, 0f, 600f, 400f, Paint().apply { color = Color.argb(128, 0, 255, 0) })
            else source.eraseColor(Color.BLUE)
            try {
                context.contentResolver.openOutputStream(uri)!!.use { assertTrue(source.compress(if (png) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 95, it)) }
                val encoded = checkNotNull(readAnnouncementImage(context.contentResolver, uri))
                assertTrue(Base64.decode(encoded, Base64.NO_WRAP).size <= 36 * 1024)
                val normalized = checkNotNull(decodeAnnouncementImage(encoded))
                try {
                    assertTrue(normalized.width <= 512 && normalized.height <= 512)
                    if (png) {
                        val white = normalized.getPixel(0, 0)
                        assertTrue(Color.red(white) > 240 && Color.green(white) > 240 && Color.blue(white) > 240)
                        val mixed = normalized.getPixel(normalized.width / 2, normalized.height / 2)
                        assertTrue(Color.green(mixed) > 230 && Color.red(mixed) in 100..155)
                    } else assertTrue(Color.blue(normalized.getPixel(0, 0)) > 230)
                } finally { normalized.recycle() }
            } finally { source.recycle(); context.contentResolver.delete(uri, null, null) }
        }
        val noisy = Bitmap.createBitmap(1024, 768, Bitmap.Config.ARGB_8888)
        val random = java.util.Random(37)
        val pixels = IntArray(noisy.width * noisy.height) { Color.rgb(random.nextInt(256), random.nextInt(256), random.nextInt(256)) }
        noisy.setPixels(pixels,0,noisy.width,0,0,noisy.width,noisy.height)
        val file = File.createTempFile("critical-noise", ".png", context.cacheDir)
        try {
            file.outputStream().use { noisy.compress(Bitmap.CompressFormat.PNG,100,it) }
            val result=checkNotNull(readAnnouncementImage(context.contentResolver,Uri.fromFile(file)))
            assertTrue(Base64.decode(result,Base64.NO_WRAP).size<=36*1024)
            assertNull(decodeAnnouncementImage(result+"AAAA".repeat(20000)))
        } finally { noisy.recycle(); file.delete() }
    }
    @Test fun invalidImageAndProviderPermissionDenialAreNotAccepted() {
        val bad=File.createTempFile("critical-invalid",".png",context.cacheDir)
        try { bad.writeText("not an image"); assertNull(readAnnouncementImage(context.contentResolver,Uri.fromFile(bad))) }
        finally { bad.delete() }
        try {
            readAnnouncementImage(context.contentResolver,Uri.parse("content://com.studybuddy.app.test.denied/image"))
            fail("A denied content URI must not be treated as a successful attachment")
        } catch (_: SecurityException) { }
        assertNull(decodeAnnouncementImage("not-a-jpeg"))
    }
}
