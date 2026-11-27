package com.studybuddy.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.geometry.Offset
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.firestore.Source
import com.studybuddy.app.notifications.FirebaseConnection
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class NotificationHistorySwipeTest {
    private val arguments get() = InstrumentationRegistry.getArguments()
    private val compose by lazy { createAndroidComposeRule<MainActivity>() }
    @get:Rule val scenario = optInComposeRule({ compose }) {
        BuildConfig.USE_FIREBASE_EMULATORS && arguments.getString("historySwipe") == "true"
    }

    private val sentTitle = "History swipe sent"
    private val scheduledTitle = "History swipe scheduled"
    private val confirmation = "Delete from history?"

    @Test fun swipeBothWaysAndHideOnlyTheSentAnnouncement() {
        val auth = FirebaseConnection.auth()
        val uid = checkNotNull(arguments.getString("fixtureUid"))
        val email = "$uid@example.test"
        Tasks.await(auth.signInWithEmailAndPassword(email, "EmulatorFixture123!"), 20, TimeUnit.SECONDS)
        openHistory()

        val record = FirebaseConnection.firestore().collection("users").document(uid)
            .collection("announcements").document("sent-history-fixture")
        val original = Tasks.await(record.get(Source.SERVER), 15, TimeUnit.SECONDS).data.orEmpty()
        assertEquals("delivered", original["status"])

        swipeCard(scheduledTitle, toRight = false)
        compose.onNodeWithText(confirmation).assertDoesNotExist()
        val close = hasText("Close") and hasClickAction()
        if (compose.onAllNodes(close).fetchSemanticsNodes().isNotEmpty()) compose.onNode(close).performClick()
        card(scheduledTitle).assertExists()

        swipeCard(sentTitle, toRight = true)
        waitFor(confirmation)
        compose.onNodeWithText("Cancel").performClick()
        card(sentTitle).assertExists()

        swipeCard(sentTitle, toRight = false)
        waitFor(confirmation)
        compose.onNode(hasText("Delete") and hasClickAction()).performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText(sentTitle).fetchSemanticsNodes().isEmpty() }
        val hidden = Tasks.await(record.get(Source.SERVER), 15, TimeUnit.SECONDS).data.orEmpty()
        assertTrue(hidden["hiddenFromTeacherHistory"] == true)
        assertEquals(original, hidden - "hiddenFromTeacherHistory")
        card(scheduledTitle).assertExists()
    }

    @Test fun hiddenHistoryStaysHiddenAfterAppRestart() {
        val uid = checkNotNull(arguments.getString("fixtureUid"))
        assertEquals(uid, FirebaseConnection.auth().currentUser?.uid)
        openHistory()
        compose.onNodeWithText(sentTitle).assertDoesNotExist()
    }

    private fun openHistory() {
        waitFor("Teacher Home")
        compose.onNode(hasText("Notifications") and hasClickAction()).performClick()
        waitFor(scheduledTitle)
    }

    private fun waitFor(label: String) = compose.waitUntil(20_000) {
        compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty()
    }

    private fun card(title: String) = compose.onNode(hasText(title) and hasClickAction())

    private fun swipeCard(title: String, toRight: Boolean) {
        card(title).performScrollTo().performTouchInput {
            val left = Offset(width * 0.15f, center.y)
            val right = Offset(width * 0.85f, center.y)
            swipe(if (toRight) left else right, if (toRight) right else left)
        }
    }
}
