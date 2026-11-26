package com.studybuddy.app

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import com.studybuddy.app.notifications.Announcement
import com.studybuddy.app.notifications.AnnouncementType
import com.studybuddy.app.notifications.LinkedRecord
import org.junit.Rule
import org.junit.Test

class LinkedRecordValidationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun malformedLinksShowAnExplanationAndGeneralAnnouncementsHaveNoLinkError() {
        val base = Announcement("notice", "Title", "Body", "", false, false,
            AnnouncementType.GENERAL, null, null, null, 0, null, 0, 0, null, null, null)
        val item = mutableStateOf(base)
        compose.setContent { LinkedRecord(item.value) }
        val message = "This linked record is no longer available."
        compose.onNodeWithText(message).assertDoesNotExist()
        for (invalid in listOf(
            base.copy(linkKind = "lesson", linkId = "lesson"),
            base.copy(teacherUid = "teacher", linkKind = "lesson", linkId = "bad/id"),
            base.copy(teacherUid = "teacher", linkKind = "unknown", linkId = "record"),
            base.copy(teacherUid = "teacher", linkKind = "coursework"),
        )) {
            compose.runOnIdle { item.value = invalid }
            compose.onNodeWithText(message).assertIsDisplayed()
        }
    }
}