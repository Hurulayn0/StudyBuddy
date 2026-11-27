package com.studybuddy.app

import com.studybuddy.app.notifications.Announcement
import com.studybuddy.app.notifications.AnnouncementType
import com.studybuddy.app.notifications.announcementFields
import com.studybuddy.app.notifications.deliveryLabel
import com.studybuddy.app.notifications.linkedCourseworkDeliveries
import com.studybuddy.app.notifications.scheduledAnnouncementTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class AnnouncementDeliveryTest {
    private val delivery = Announcement(
        id = "notice", title = "Test", body = "Details", status = "delivered", read = false,
        retryable = false, type = AnnouncementType.GENERAL, submittedAt = null, completedAt = null,
        pushSentAt = null, recipientCount = 2, recipientsWithPush = 2, pushAccepted = 2,
        pushUnconfirmed = 0, createdAt = null, recipients = null, intendedRecipientCount = 2,
    )

    @Test fun allRecipientsWithAcceptedPushShowSent() {
        assertEquals("Sent · FCM accepted", delivery.deliveryLabel())
    }

    @Test fun rejectedOrNoEligibleRecipientShowsFailed() {
        assertEquals("Failed · Check teacher access and student assignments", delivery.copy(status = "rejected").deliveryLabel())
        assertEquals("Failed · No eligible recipients", delivery.copy(recipientCount = 0).deliveryLabel())
    }

    @Test fun queuedAndScheduledShowPending() {
        assertEquals("Pending · Waiting for delivery", delivery.copy(status = "queued").deliveryLabel())
        assertEquals("Pending · Scheduled", delivery.copy(status = "scheduled").deliveryLabel())
    }

    @Test fun inboxOnlyOrIncompleteFcmCoverageShowsPartial() {
        assertEquals("Partial · Inbox saved, no registered devices",
            delivery.copy(pushAccepted = 0, recipientsWithPush = 0).deliveryLabel())
        assertEquals("Partial · Inbox saved, push unconfirmed",
            delivery.copy(pushAccepted = 0, recipientsWithPush = 0, pushUnconfirmed = 1).deliveryLabel())
        assertEquals("Partial · FCM accepted some deliveries",
            delivery.copy(recipientCount = 1, recipientsWithPush = 1, pushAccepted = 1).deliveryLabel())
        assertEquals("Partial · FCM accepted some deliveries",
            delivery.copy(recipientsWithPush = 1, pushAccepted = 1).deliveryLabel())
    }

    @Test fun scheduledIstanbulTimeUsesTheCorrectUtcDateAtMidnight() {
        val time = scheduledAnnouncementTime(LocalDate.of(2026, 11, 28), LocalTime.of(0, 15), ZoneId.of("Europe/Istanbul"))
        assertEquals(Instant.parse("2026-11-27T21:15:00Z"), time.toInstant())

        val fields = announcementFields("Title", "Body", "general", listOf("student"), null, null, null, null,
            sendNow = false, scheduledFor = time)
        assertEquals("scheduled", fields["status"])
        assertEquals(time, fields["scheduledFor"])
        assertFalse(fields.containsKey("sentAt"))
    }

    @Test fun courseworkSummaryIncludesOnlyItsLinkedDeliveries() {
        val assignment = delivery.copy(
            id = "assignment-notice", type = AnnouncementType.ASSIGNMENT,
            linkKind = "coursework", linkId = "assignment",
        )
        val exam = assignment.copy(id = "exam-notice", type = AnnouncementType.EXAM, linkId = "exam")
        val lesson = delivery.copy(id = "lesson-notice", linkKind = "lesson", linkId = "assignment")
        val records = listOf(assignment, exam, lesson)

        assertEquals(listOf(assignment), records.linkedCourseworkDeliveries("assignment"))
        assertEquals(listOf(exam), records.linkedCourseworkDeliveries("exam"))
        assertEquals("Sent · FCM accepted", records.linkedCourseworkDeliveries("exam").single().deliveryLabel())
    }

}
