const { onDocumentWritten } = require("firebase-functions/v2/firestore");
const { defineString } = require("firebase-functions/params");
const { deliverAnnouncement } = require("./delivery");
const region = defineString("ANNOUNCEMENT_REGION", { default: "us-central1" });
// Optional paid deployment adapter. The free local worker uses delivery.js directly.
exports.deliverAnnouncement = onDocumentWritten({
  document: "users/{teacherUid}/announcements/{announcementId}",
  region, retry: true, minInstances: 0, maxInstances: 1,
  concurrency: 10, memory: "256MiB", timeoutSeconds: 540,
}, deliverAnnouncement);