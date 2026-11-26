package com.studybuddy.app

import android.os.Build
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.FirebaseConnection
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

class CourseManagementTest {

    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenarioRule = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("courseManagement") == "true"
    }
    private fun waitText(text: String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
    private fun click(text: String) { compose.onNodeWithText(text).performScrollTo().performClick() }

    @Test fun teacherCanRemoveReassignCreateEditAndDeleteWithoutDeletingExistingCourse() {
        assumeTrue(BuildConfig.USE_FIREBASE_EMULATORS &&
            InstrumentationRegistry.getArguments().getString("courseManagement") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, android.Manifest.permission.POST_NOTIFICATIONS)
        Tasks.await(FirebaseConnection.auth().signInWithEmailAndPassword("teacher-device@example.test", "DeviceTest123!"), 15, TimeUnit.SECONDS)
        waitText("Teacher Home")
        click("Manage lessons")
        waitText("Assign students (1)")
        click("Assign students (1)")
        compose.onNode(isToggleable()).performScrollTo().performClick()
        waitText("Assign students (0)")
        compose.onNode(isToggleable()).performScrollTo().performClick()
        waitText("Assign students (1)")
        click("+ Add lesson")
        val name = "UI regression ${System.currentTimeMillis()}"
        compose.onNodeWithText("Lesson name").performTextInput(name)
        compose.onNodeWithText("Teacher").performTextInput("Regression teacher")
        compose.onNodeWithText("Room").performTextInput("B201")
        click("Save lesson")
        waitText("Lesson saved.")
        val lessons = FirebaseConnection.firestore().collection("users").document("device_teacher").collection("lessons")
        val created = Tasks.await(lessons.whereEqualTo("name", name).get(Source.SERVER), 15, TimeUnit.SECONDS).documents.single().reference
        try {
            compose.onAllNodesWithText("Edit lesson").onFirst().performScrollTo().performClick()
            compose.onNodeWithText("Room").performScrollTo().performTextReplacement("B202")
            click("Save lesson")
            compose.waitUntil(15_000) { Tasks.await(created.get(Source.SERVER), 10, TimeUnit.SECONDS).getString("room") == "B202" }
            compose.onAllNodesWithText("Delete lesson").onFirst().performScrollTo().performClick()
            compose.waitUntil(15_000) { !Tasks.await(created.get(Source.SERVER), 10, TimeUnit.SECONDS).exists() }
            assertTrue(Tasks.await(lessons.document("device_course").get(Source.SERVER), 10, TimeUnit.SECONDS).exists())
            assertEquals(listOf("device_student"), Tasks.await(lessons.document("device_course").get(Source.SERVER), 10, TimeUnit.SECONDS).get("students"))
        } finally { Tasks.await(created.delete(), 10, TimeUnit.SECONDS) }
        println("StudyBuddy course UI: remove/reassign membership, create, edit and delete passed; existing course retained")
    }
}