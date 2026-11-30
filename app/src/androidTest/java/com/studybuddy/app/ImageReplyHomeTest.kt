package com.studybuddy.app

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import android.view.accessibility.AccessibilityNodeInfo
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.AnnouncementNotifications
import com.studybuddy.app.notifications.FirebaseConnection
import com.studybuddy.app.notifications.decodeAnnouncementImage
import com.studybuddy.app.notifications.readAnnouncementImage
import com.studybuddy.app.notifications.saveAnnouncementSubmission
import com.studybuddy.app.notifications.userDocument
import java.io.File
import java.text.DateFormat
import java.util.UUID
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class ImageReplyHomeTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrumentation.targetContext
    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenario = optInComposeRule({ compose }) {
        InstrumentationRegistry.getArguments().getString("imageReplyHome") == "true" &&
            (BuildConfig.USE_FIREBASE_EMULATORS || InstrumentationRegistry.getArguments().getString("liveImageReply") == "true")
    }

    private val liveConfig by lazy {
        if (BuildConfig.USE_FIREBASE_EMULATORS) null else org.json.JSONObject(
            File(checkNotNull(context.getExternalFilesDir("verification-private")), "image-reply-config.json").readText())
            .also { config ->
                for (role in listOf("teacher", "student", "second"))
                    check(config.getJSONObject(role).getString("uid").matches(Regex("sbdual_[a-f0-9]{16}_(teacher|student|otherStudent)")))
            }
    }
    private val teacher get() = liveConfig?.getJSONObject("teacher")?.getString("uid") ?: "device_teacher"
    private val student get() = liveConfig?.getJSONObject("student")?.getString("uid") ?: "device_student"
    private val otherStudent get() = liveConfig?.getJSONObject("second")?.getString("uid") ?: "device_second_student"
    private val imageTitle get() = "Picker announcement $run"
    private val plainTitle get() = "Plain announcement $run"
    private val run get() = checkNotNull(InstrumentationRegistry.getArguments().getString("replyRun"))
    private val imageReply = "Image reply from the notification panel"
    private val plainReply = "Plain reply from the notification panel"

    @Test fun teacherSubmissionTriggersInstantCloudDelivery() {
        check(!BuildConfig.USE_FIREBASE_EMULATORS)
        signIn("teacher")
        val source = announcement("Picker announcement realfcm1128")
        val image = checkNotNull(source.getString("imageJpeg"))
        val notice = userDocument(teacher).collection("announcements").document()
        val started = SystemClock.elapsedRealtime()
        Tasks.await(saveAnnouncementSubmission(teacher, notice.id, "Instant Android $run",
            "Android submission and automatic cloud trigger test", "general", listOf(student),
            null, null, java.util.Date(System.currentTimeMillis() + 3600000), true, null, image), 20, TimeUnit.SECONDS)
        await(30_000, "Android-triggered cloud delivery") {
            Tasks.await(notice.get(Source.SERVER), 5, TimeUnit.SECONDS).getString("status") == "delivered"
        }
        val sent = Tasks.await(notice.get(Source.SERVER), 5, TimeUnit.SECONDS)
        assertEquals(1L, sent.getLong("pushAccepted"))
        assertEquals(1L, sent.getLong("recipientCount"))
        val result = org.json.JSONObject().put("announcementId", notice.id)
            .put("elapsedMs", SystemClock.elapsedRealtime() - started).put("fcmAccepted", 1)
        val directory = checkNotNull(context.getExternalFilesDir("verification"))
        File(directory, "instant-android-result.json").writeText(result.toString())
    }

    @Test fun teacherUsesThePickerAndSeesTwoLiveReplies() {
        signIn("teacher")
        waitText("Teacher Home")
        waitText("Recent notification activity")
        waitText("No notifications submitted yet.")
        click("Lesson management")
        waitText("Lesson management")
        click("Home")
        click("Notification history")
        waitText("No student replies yet.")
        click("Home")

        val draftTitle = "Audience draft $run ${UUID.randomUUID()}"
        openComposer(draftTitle)
        compose.onNodeWithText("Selected Students").assertExists()
        assertSelection(false)
        click("Select All")
        assertSelection(true)
        click("Deselect All")
        assertSelection(false)
        compose.onNodeWithText("All Students").assertDoesNotExist()
        click("Select All")
        click("Save draft")
        assertEquals(setOf(student, otherStudent), (announcement(draftTitle).get("targets") as List<*>).toSet())

        val first = "studybuddy-first-$run.jpg"
        val replacement = "studybuddy-replacement-$run.png"
        val attachments = listOf(mediaFile(first, Color.BLUE), mediaFile(replacement, Color.MAGENTA))
        try {
            val invalid = File.createTempFile("invalid-image", ".jpg", context.cacheDir)
            try {
                invalid.writeText("Invalid image")
                assertNull(readAnnouncementImage(context.contentResolver, Uri.fromFile(invalid)))
            } finally {
                invalid.delete()
            }
            click("Home")
            openComposer(imageTitle)
            selectOneStudent()
            chooseDocument("Attach image", first)
            waitForPreview()
            chooseDocument("Replace image", replacement)
            waitForPreview()
            click("Remove image")
            compose.onNodeWithContentDescription("Selected image preview").assertDoesNotExist()
            chooseDocument("Attach image", replacement)
            waitForPreview()
            click("Assignment")
            click("Exam")
            click("Assignment")
            if (liveConfig != null) { click("Link a lesson, assignment or exam"); click("Lesson: Device verification course") }
            click("Send Now")
            val picture = announcement(imageTitle)
            assertEquals(listOf(student), picture.get("targets"))
            assertEquals("assignment", picture.getString("type"))
            val encoded = checkNotNull(picture.getString("imageJpeg"))
            assertTrue(Base64.decode(encoded, Base64.NO_WRAP).size <= 36 * 1024)
            val jpeg = checkNotNull(decodeAnnouncementImage(encoded))
            try { assertTrue(Color.red(jpeg.getPixel(0, 0)) > 220 && Color.blue(jpeg.getPixel(0, 0)) > 220) }
            finally { jpeg.recycle() }
            val work = Tasks.await(userDocument(teacher).collection("coursework").document(picture.id).get(Source.SERVER), 15, TimeUnit.SECONDS)
            assertEquals(imageTitle, work.getString("title"))
            if (liveConfig == null) assertEquals(true, work.getBoolean("standalone"))
            else assertEquals("device_course", work.getString("lessonId"))
            assertEquals(listOf(student), work.get("students"))
            assertTrue(checkNotNull(work.getDate("due")).after(java.util.Date()))
            awaitTeacherReply(picture.id, imageReply)

            click("Home")
            sendPlainAndVerifyReply()
            openComposer("Exam task $run")
            selectOneStudent()
            click("Exam")
            if (liveConfig != null) { click("Link a lesson, assignment or exam"); click("Lesson: Device verification course") }
            click("Send Now")
            val exam = announcement("Exam task $run")
            assertTrue(Tasks.await(userDocument(teacher).collection("coursework").document(exam.id).get(Source.SERVER), 15, TimeUnit.SECONDS).exists())
        } finally {
            attachments.forEach { context.contentResolver.delete(it, null, null) }
        }
    }

    private fun sendPlainAndVerifyReply() {
        openComposer(plainTitle)
        selectOneStudent()
        click("Send Now")
        val plain = announcement(plainTitle)
        verifyPlainReply(plain)
    }

    private fun verifyPlainReply(plain: DocumentSnapshot) {
        assertEquals(listOf(student), plain.get("targets"))
        assertNull(plain.getString("imageJpeg"))
        awaitTeacherReply(plain.id, plainReply)
        assertEquals(2, Tasks.await(userDocument(teacher).collection("announcementReplies").get(Source.SERVER),
            10, TimeUnit.SECONDS).size())
        click("Home")
        waitText("Sent 2")
    }

    @Test fun teacherContinuesPlainAndExamAfterImage() {
        signIn("teacher")
        waitText("Teacher Home")
        sendPlainAndVerifyReply()
        openComposer("Exam task $run")
        selectOneStudent()
        click("Exam")
        click("Link a lesson, assignment or exam")
        click("Lesson: Device verification course")
        click("Send Now")
        announcement("Exam task $run")
    }

    @Test fun teacherContinuesWithPlainAnnouncementAfterImageReply() {
        signIn("teacher")
        waitText("Teacher Home")
        sendPlainAndVerifyReply()
    }

    @Test fun teacherObservesDeliveredPlainAnnouncementReply() {
        signIn("teacher")
        waitText("Teacher Home")
        val plain = announcement(plainTitle)
        click("Notification history")
        waitText("Student replies")
        android.util.Log.i("StudyBuddyImageReply", "Teacher observing $run")
        verifyPlainReply(plain)
    }

    @Test fun studentHomeAndBothSystemPanelReplies() {
        allowNotifications()
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        signIn("second")
        waitText("No announcements yet.")
        waitText("No upcoming assignments or exams.")
        signIn("student")
        waitText("Hello, " + (liveConfig?.getJSONObject("student")?.getString("email")?.substringBefore('@') ?: "student-device") + "!")
        compose.waitUntil(25_000) { compose.onAllNodesWithText("Unread", substring = true).fetchSemanticsNodes().isNotEmpty() }
        waitText("Recent Notifications")
        waitText("Device assignment")
        waitText("Device exam")
        val homeNotices=Tasks.await(userDocument(student).collection("inbox").orderBy("sentAt",com.google.firebase.firestore.Query.Direction.DESCENDING).get(Source.SERVER),15,TimeUnit.SECONDS).documents
        homeNotices.take(3).forEach { compose.onNodeWithText(it.getString("title")!!).assertExists() }
        homeNotices.drop(3).forEach { compose.onNodeWithText(it.getString("title")!!).assertDoesNotExist() }
        val latest=homeNotices.first().getString("title")!!
        compose.onNodeWithText(latest).performScrollTo().performClick()
        waitText(latest)
        click("‹ Back")
        click("Study timer")
        waitText("Study time")
        click("‹ Back")
        click("My lessons")
        waitText("Device verification course")
        click("‹ Back")
        click("View tasks")
        waitText("My tasks")
        click("Home")
        click("View notifications")
        waitText("Teacher announcements")
        android.util.Log.i("StudyBuddyImageReply", "Ready $run")

        receiveAndReply(imageTitle, imageReply, image = true)
        receiveAndReply(plainTitle, plainReply, image = false)
        click("Home")
        click("View tasks")
        waitText(imageTitle)
        waitText("Exam task $run", 120_000)
        compose.onNodeWithText(imageTitle).performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Exam task $run").performScrollTo().assertIsDisplayed()
        signIn("second")
        waitText("No upcoming assignments or exams.")
        click("View tasks")
        waitText("No assigned coursework yet.")
        compose.onNodeWithText(imageTitle).assertDoesNotExist()
        compose.onNodeWithText("Exam task $run").assertDoesNotExist()
        println("PASS: selected-only PNG, system-panel replies, Home upper sections, and real Assignment/Exam Tasks; unselected student excluded")
    }

    @Test fun studentRepliesToRealDeliveredImageAndPlain() {
        check(!BuildConfig.USE_FIREBASE_EMULATORS)
        allowNotifications()
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        signIn("student")
        waitText("View notifications")
        click("View notifications")
        receiveAndReply(imageTitle, imageReply, image = true)
        receiveAndReply(plainTitle, plainReply, image = false)
        click("Home")
        click("View tasks")
        waitText(imageTitle)
        waitText("Exam task $run", 120_000)
    }

    @Test fun studentRendersDeliveredImageInExpandedPanel() {
        allowNotifications()
        instrumentation.uiAutomation.serviceInfo = instrumentation.uiAutomation.serviceInfo.apply {
            flags = flags or android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        signIn("student")
        click("View notifications")
        waitText(imageTitle)
        val inbox = receivedAnnouncement(imageTitle)
        AnnouncementNotifications.cancelVisible(context)
        context.getSharedPreferences("announcement_push_receipts", Context.MODE_PRIVATE).edit().remove("$student/${inbox.id}").commit()
        AnnouncementNotifications.receive(context, student, inbox.id)
        val manager = context.getSystemService(NotificationManager::class.java)
        await(25_000,"Big Picture enrichment") {
            manager.activeNotifications.any { it.notification.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.BigPictureStyle::class.java.name }
        }
        shell("input keyevent KEYCODE_HOME")
        // Heads-up cards can expose actions while hiding Big Picture. Inspect the full shade instead.
        SystemClock.sleep(6000)
        shell("cmd statusbar expand-notifications")
        val titleNode = requireSystemNode("Image in notification shade") { it.text?.toString() == imageTitle && notificationRow(it) != null }
        val row = checkNotNull(notificationRow(titleNode))
        findInTree(row) { it.contentDescription?.toString()?.startsWith("Expand") == true }?.let(::tap)
        await(15_000,"Rendered magenta PNG fixture in expanded Android notification") {
            val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return@await false
            try {
                var colored=0
                for(y in 0 until bitmap.height step 4) for(x in 0 until bitmap.width step 4) {
                    val pixel=bitmap.getPixel(x,y)
                    if(Color.red(pixel)>210 && Color.blue(pixel)>210 && Color.green(pixel)<50) colored++
                }
                colored>1000
            } finally { bitmap.recycle() }
        }
        screenshot("big-picture-rendered")
        tap(requireSystemNode("Open image announcement") { it.text?.toString() == imageTitle && notificationRow(it) != null })
        waitText(imageTitle)
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Attached announcement image")).fetchSemanticsNodes().isNotEmpty() }
    }
    @Test fun studentPostsDeliveredPlainAnnouncementForSystemPanel() {
        allowNotifications()
        signIn("student")
        click("View notifications")
        waitText(plainTitle)
        val inbox = receivedAnnouncement(plainTitle)
        // Replay only this emulator receipt when SystemUI interaction requires a retry.
        context.getSharedPreferences("announcement_push_receipts", Context.MODE_PRIVATE).edit()
            .remove("$student/${inbox.id}").apply()
        AnnouncementNotifications.receive(context, student, inbox.id)
        val manager = context.getSystemService(NotificationManager::class.java)
        await(25_000, "Delivered plain Android notification") {
            manager.activeNotifications.any { notice ->
                notice.tag == "teacher_announcements:$student:${inbox.id}" &&
                    notice.notification.extras.getString(Notification.EXTRA_TEMPLATE) == Notification.BigTextStyle::class.java.name &&
                    notice.notification.extras.getCharSequence(Notification.EXTRA_TITLE).toString() == plainTitle
            }
        }
    }

    private fun allowNotifications() {
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun receivedAnnouncement(title: String) = Tasks.await(
        userDocument(student).collection("inbox").whereEqualTo("title", title).get(Source.SERVER),
        10, TimeUnit.SECONDS,
    ).documents.single()

    private fun receiveAndReply(title: String, body: String, image: Boolean) {
        waitText(title, 240_000)
        val inbox = receivedAnnouncement(title)
        assertEquals(teacher, inbox.getString("teacherUid"))
        val manager = context.getSystemService(NotificationManager::class.java)
        val tag = "teacher_announcements:$student:${inbox.id}"
        val expectedTemplate = if (image) Notification.BigPictureStyle::class.java.name else Notification.BigTextStyle::class.java.name
        var notice: Notification? = null
        await(25_000, "Android notification styled for $title") {
            notice = manager.activeNotifications.singleOrNull { it.tag == tag }?.notification
            notice?.extras?.getString(Notification.EXTRA_TEMPLATE) == expectedTemplate &&
                notice?.extras?.getCharSequence(Notification.EXTRA_TITLE).toString() == title
        }
        val notification = checkNotNull(notice)
        if (image) assertTrue(notification.extras.containsKey("android.picture") || notification.extras.containsKey("android.pictureIcon"))
        val action = notification.actions.single { it.title.toString() == "Reply" }
        shell("input keyevent KEYCODE_HOME")
        shell("cmd statusbar expand-notifications")
        val titleNode = requireSystemNode("System notification $title") { it.text?.toString() == title && notificationRow(it) != null }
        val row = checkNotNull(notificationRow(titleNode))
        if (findInTree(row) { it.text?.toString() == "Reply" } == null) {
            tap(checkNotNull(findInTree(row) { it.contentDescription?.toString()?.startsWith("Expand") == true }))
        }
        val replyButton = requireNoticeControl(title, "SystemUI Reply") { it.text?.toString() == "Reply" }
        screenshot(if (image) "expanded-image" else "expanded-plain")
        tap(replyButton)
        val editor = requireNoticeControl(title, "SystemUI RemoteInput editor") { it.viewIdResourceName?.endsWith(":id/remote_input_text") == true }
        assertTrue(editor.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, body)
        }))
        tap(requireNoticeControl(title, "SystemUI Send reply") { it.viewIdResourceName?.endsWith(":id/remote_input_send") == true })

        val original = inbox.id.removePrefix("${teacher}_")
        val requestId = UUID.nameUUIDFromBytes("$student/${inbox.id}/android-reply".toByteArray(Charsets.UTF_8))
        val reply = userDocument(teacher).collection("announcementReplies").document("$student~$original~$requestId")
        await(30_000, "Reply written from Android panel") {
            Tasks.await(reply.get(Source.SERVER), 5, TimeUnit.SECONDS).getString("body") == body
        }
        val input = checkNotNull(action.remoteInputs).single()
        val same = Intent()
        RemoteInput.addResultsToIntent(arrayOf(input), same, Bundle().apply { putCharSequence(input.resultKey, body) })
        action.actionIntent.send(context, 0, same)

        // A user taps through SystemUI. Calling PendingIntent.send() from the background test
        // process is intentionally blocked by Android 14 and does not simulate that gesture.
        shell("cmd statusbar expand-notifications")
        tap(requireSystemNode("Tap delivered announcement") { it.text?.toString() == title && notificationRow(it) != null })
        waitText(title)
        if (image) compose.waitUntil(20_000) {
            compose.onAllNodes(hasContentDescription("Attached announcement image")).fetchSemanticsNodes().isNotEmpty()
        }
        click("‹ Back")
        click("Home")
        click("View notifications")
    }

    private fun awaitTeacherReply(announcementId: String, body: String) {
        waitText(body, 240_000)
        val reply = Tasks.await(userDocument(teacher).collection("announcementReplies").whereEqualTo("announcementId", announcementId)
            .get(Source.SERVER), 15, TimeUnit.SECONDS).documents.single()
        assertEquals(student, reply.getString("studentUid"))
        waitText("Local student")
        val date = checkNotNull(reply.getDate("createdAt"))
        waitText(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(date))
    }

    private fun openComposer(title: String) {
        click("Create Announcement")
        compose.onNodeWithText("Title").performScrollTo().performTextInput(title)
        compose.onNodeWithText("Description").performScrollTo().performTextInput("Local two-device verification")
        compose.onNodeWithText("1 recipients").assertDoesNotExist()
        compose.onNodeWithText("Students (2)").assertDoesNotExist()
    }

    private fun selectOneStudent() {
        compose.onNodeWithText("Selected Students").assertExists()
        click("Deselect All")
        compose.onNodeWithTag("student-$student").performScrollTo().performClick().assertIsOn()
        compose.onNodeWithTag("student-$otherStudent").assertIsOff()
        compose.onNodeWithText("1 recipients").assertDoesNotExist()
    }

    private fun assertSelection(on: Boolean) {
        for (uid in listOf(student, otherStudent)) {
            val node = compose.onNodeWithTag("student-$uid")
            if (on) node.assertIsOn() else node.assertIsOff()
        }
    }

    private fun announcement(title: String): DocumentSnapshot {
        var saved: DocumentSnapshot? = null
        await(25_000, "Server acknowledgement of $title") {
            saved = Tasks.await(userDocument(teacher).collection("announcements").whereEqualTo("title", title).get(Source.SERVER),
                10, TimeUnit.SECONDS).documents.singleOrNull()
            saved != null
        }
        return checkNotNull(saved)
    }

    private fun chooseDocument(action: String, file: String) {
        val names = setOf(file, file.substringBeforeLast('.'))
        val matchesFile: (AccessibilityNodeInfo) -> Boolean = { node ->
            val label = node.contentDescription?.toString().orEmpty()
            node.text?.toString() in names || names.any { label == it || label.startsWith("$it,") }
        }
        click(action)
        var row = findSystemNode(5000, matchesFile)
        if (row == null) {
            val roots = requireSystemNode("Open storage locations") {
                it.contentDescription?.toString() in setOf("Show roots", "Open navigation drawer")
            }
            tap(roots)
            tap(requireSystemNode("Images") { it.text?.toString() == "Images" })
            findSystemNode(3500) { it.text?.toString() == "StudyBuddyTest" }?.let(::tap)
            row = requireSystemNode("Selected JPEG document", matchesFile)
        }
        val bounds = Rect().also(row::getBoundsInScreen)
        check(!bounds.isEmpty && row.isVisibleToUser) { "Selected JPEG is outside the Android file picker" }
        shell("input tap ${bounds.centerX()} ${bounds.centerY()}")
    }

    private fun mediaFile(name: String, color: Int): Uri {
        val uri = checkNotNull(context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, if (name.endsWith(".png")) "image/png" else "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/StudyBuddyTest/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }))
        checkNotNull(context.contentResolver.openOutputStream(uri)).use { output ->
            val bitmap = Bitmap.createBitmap(72, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(color) }
            try { assertTrue(bitmap.compress(if (name.endsWith(".png")) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, output)) }
            finally { bitmap.recycle() }
        }
        context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    }

    private fun waitForPreview() = compose.waitUntil(20_000) {
        compose.onAllNodes(hasContentDescription("Selected image preview")).fetchSemanticsNodes().isNotEmpty()
    }

    private fun waitText(text: String, timeout: Long = 25_000) = compose.waitUntil(timeout) {
        runCatching { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }.getOrDefault(false)
    }

    private fun click(text: String) {
        val target = hasText(text) and hasClickAction() and isEnabled()
        compose.waitUntil(20_000) { compose.onAllNodes(target).fetchSemanticsNodes().size == 1 }
        val node = compose.onNode(target)
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
    }

    private fun signIn(role: String) {
        val account = liveConfig?.getJSONObject(role)
        Tasks.await(FirebaseConnection.auth().signInWithEmailAndPassword(account?.getString("email") ?: "$role-device@example.test", account?.getString("password") ?: "DeviceTest123!"),
            20, TimeUnit.SECONDS)
    }

    private fun requireSystemNode(label: String, condition: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo =
        checkNotNull(findSystemNode(15_000, condition)) { "Missing Android control: $label" }

    private fun notificationRow(node: AccessibilityNodeInfo): AccessibilityNodeInfo? = generateSequence(node) { it.parent }
        .firstOrNull { it.viewIdResourceName == "com.android.systemui:id/expandableNotificationRow" }

    private fun requireNoticeControl(title: String, label: String, condition: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo =
        requireSystemNode(label) { node -> condition(node) && notificationRow(node)?.let { row ->
            findInTree(row) { it.text?.toString() == title } != null
        } == true }

    private fun findInTree(node: AccessibilityNodeInfo, condition: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (condition(node)) return node
        for (i in 0 until node.childCount) node.getChild(i)?.let { findInTree(it, condition)?.let { result -> return result } }
        return null
    }

    private fun findSystemNode(timeout: Long, condition: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        val deadline = SystemClock.elapsedRealtime() + timeout
        do {
            val automation = instrumentation.uiAutomation
            val roots = listOfNotNull(automation.rootInActiveWindow) + automation.windows.mapNotNull { it.root }
            for (root in roots) findInTree(root, condition)?.let { return it }
            SystemClock.sleep(150)
        } while (SystemClock.elapsedRealtime() < deadline)
        return null
    }

    private fun tap(node: AccessibilityNodeInfo) {
        var target: AccessibilityNodeInfo? = node
        while (target != null) {
            if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return
            target = target.parent
        }
        error("Android control could not be clicked")
    }

    private fun shell(command: String) {
        android.os.ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }
    }

    private fun screenshot(name: String) {
        val bitmap = instrumentation.uiAutomation.takeScreenshot() ?: return
        val dir = checkNotNull(context.getExternalFilesDir("verification"))
        try { File(dir, "$name-$run.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        finally { bitmap.recycle() }
    }

    private fun await(timeout: Long, label: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + timeout
        while (SystemClock.elapsedRealtime() < deadline) {
            if (condition()) return
            SystemClock.sleep(150)
        }
        fail(label)
    }
}
