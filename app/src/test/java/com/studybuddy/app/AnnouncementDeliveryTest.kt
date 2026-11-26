package com.studybuddy.app

import com.studybuddy.app.notifications.Announcement
import com.studybuddy.app.notifications.AnnouncementType
import com.studybuddy.app.notifications.deliveryLabel
import org.junit.Assert.assertEquals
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

    @Test fun onlyQueuedShowsPending() {
        assertEquals("Pending · Waiting for the desktop sender", delivery.copy(status = "queued").deliveryLabel())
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
}
