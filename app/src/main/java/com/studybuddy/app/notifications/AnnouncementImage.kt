package com.studybuddy.app.notifications

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.content.Intent
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.FirebaseFirestoreException
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val MAX_IMAGE_SIDE = 512
private const val MAX_JPEG_BYTES = 36 * 1024
private const val MAX_ENCODED_LENGTH = MAX_JPEG_BYTES * 4 / 3
private class ImageCompressionException : Exception()

internal fun readAnnouncementImage(resolver: ContentResolver, uri: Uri): String? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val largestSide = maxOf(bounds.outWidth, bounds.outHeight)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0 || bounds.outMimeType !in setOf("image/jpeg", "image/png")) return null
    var sample = 1
    while (largestSide / sample > MAX_IMAGE_SIDE * 2) sample *= 2
    val bitmap = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    } ?: return null
    val output = ByteArrayOutputStream()
    return try {
        for (side in listOf(MAX_IMAGE_SIDE, 384, 256)) {
            val scale = minOf(1f, side.toFloat() / maxOf(bitmap.width, bitmap.height))
            val scaled = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1), true)
            val opaque = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
            Canvas(opaque).apply { drawColor(Color.WHITE); drawBitmap(scaled, 0f, 0f, null) }
            try {
                for (quality in listOf(92, 85, 75, 65, 50, 35, 20)) {
                    output.reset()
                    if (opaque.compress(Bitmap.CompressFormat.JPEG, quality, output) && output.size() <= MAX_JPEG_BYTES) {
                        return Base64.encodeToString(output.toByteArray(), Base64.NO_WRAP)
                    }
                }
            } finally {
                opaque.recycle()
                if (scaled !== bitmap) scaled.recycle()
            }
        }
        throw ImageCompressionException()
    } finally {
        bitmap.recycle()
    }
}

internal fun announcementImageSaveError(error: Exception?): String {
    generateSequence<Throwable>(error) { it.cause }.filterIsInstance<AnnouncementValidationException>().firstOrNull()?.let { return it.message.orEmpty() }
    return when ((error as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
        "Firestore denied this save (PERMISSION_DENIED). Your draft and any attached image are kept. This can mean unpublished attachment/coursework rules or changed recipient access; the server does not disclose which rule failed."
        FirebaseFirestoreException.Code.UNAVAILABLE -> "Couldn't save (UNAVAILABLE). Your draft and any attached image are kept. Check your connection and retry."
        else -> "Couldn't save the announcement. Your draft and any attached image are kept. Try again."
    }
}

internal fun decodeAnnouncementImage(image: String): Bitmap? = runCatching {
    if (image.length !in 1..MAX_ENCODED_LENGTH) return null
    val bytes = Base64.decode(image, Base64.NO_WRAP)
    if (bytes.size !in 1..MAX_JPEG_BYTES) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outMimeType != "image/jpeg" || bounds.outWidth !in 1..MAX_IMAGE_SIDE || bounds.outHeight !in 1..MAX_IMAGE_SIDE) return null
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}.getOrNull()

@Composable
internal fun AnnouncementImagePicker(
    image: String?, enabled: Boolean, onBlocked: (Boolean) -> Unit, onChange: (String?) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    var ownedPermission by rememberSaveable { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf<String?>(null) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val update by rememberUpdatedState(onChange)
    val updateBlocked by rememberUpdatedState(onBlocked)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            ownedPermission = resolver.persistedUriPermissions.none { it.uri == uri } && runCatching {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); true
            }.getOrDefault(false)
            error = null
            updateBlocked(true)
            chosen = uri.toString()
        }
    }
    LaunchedEffect(chosen) {
        val uri = chosen?.let(Uri::parse) ?: return@LaunchedEffect
        val result = withContext(Dispatchers.IO) { runCatching { readAnnouncementImage(resolver, uri) } }
        if (ownedPermission) runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        ownedPermission = false
        val encoded = result.getOrNull()
        error = when {
            encoded != null -> null
            result.exceptionOrNull() is SecurityException -> "Access to this image was denied or expired. Select it again."
            result.exceptionOrNull() is ImageCompressionException -> "This image couldn't be compressed to 36 KiB. Choose a smaller photo."
            else -> "Couldn't read this image. Choose a JPEG/JPG or PNG file."
        }
        if (encoded != null) update(encoded)
        chosen = null
        updateBlocked(error != null)
    }
    image?.let { AnnouncementImage(it, description = "Selected image preview", maximumHeight = 148) }
    Row {
        TextButton(enabled = enabled && chosen == null, onClick = { picker.launch(arrayOf("image/jpeg", "image/png")) }) {
            Text(if (image == null) "Attach image" else "Replace image")
        }
        if (image != null || error != null) TextButton(enabled = enabled && chosen == null, onClick = {
            update(null)
            error = null
            updateBlocked(false)
        }) { Text("Remove image") }
    }
    if (chosen != null) Text("Preparing image…")
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
}

@Composable
internal fun AnnouncementImage(image: String, description: String = "Attached announcement image", maximumHeight: Int = 260) {
    val bitmap by produceState<Bitmap?>(null, image) {
        value = null
        value = withContext(Dispatchers.Default) { decodeAnnouncementImage(image) }
    }
    bitmap?.let { Image(it.asImageBitmap(), description, Modifier.fillMaxWidth().heightIn(max = maximumHeight.dp)) }
}
