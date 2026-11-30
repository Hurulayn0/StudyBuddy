const { createHash } = require("node:crypto");
const { getApps, initializeApp } = require("firebase-admin/app");
const { FieldValue, getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { getAuth } = require("firebase-admin/auth");
if (!getApps().length) initializeApp();
const db = getFirestore();
let messaging;
let accounts;
function setMessaging(value) { messaging = value; }
function setAccounts(value) { accounts = value; }
async function deliverAnnouncement(event) {
  const { before, after } = event.data;
  if (!after.exists || after.get("status") !== "queued" || before.get("status") === "queued") return;
  const image = after.get("imageJpeg");
  if (image != null && (typeof image !== "string" || image.length > 49152 || !new RegExp("^/9j/([A-Za-z0-9+/]{4})*([A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$").test(image))) {
    await after.ref.update({ status: "rejected", deliveryError: "INVALID_IMAGE", retryable: false });
    return;
  }
  const teacher = after.ref.parent.parent;
  const { teacherUid, announcementId } = event.params;
  const inboxId = `${teacherUid}_${announcementId}`;
  const linkKind = after.get("linkKind");
  const linkId = after.get("linkId");
  const threadId = after.get("threadId");
  const replyTo = after.get("replyTo");
  const followUp = threadId != null || replyTo != null;
  if (followUp && (typeof threadId !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(threadId) ||
      typeof replyTo !== "string" || !/^[A-Za-z0-9_-]{1,128}~[A-Za-z0-9_-]{1,128}~[a-f0-9-]{36}$/.test(replyTo) ||
      after.get("targets")?.length !== 1 || linkKind || linkId || image != null ||
      after.get("type") !== "general" || typeof after.get("body") !== "string" || after.get("body").length > 500)) {
    await after.ref.update({ status: "rejected", retryable: false });
    return;
  }
  let teacherName;
  if (followUp) {
    try {
      teacherName = (await (accounts || getAuth()).getUser(teacherUid)).displayName;
    } catch (error) {
      if (error.code !== "auth/user-not-found") throw error;
    }
  }
  const recipients = await db.runTransaction(async (tx) => {
    const current = await tx.get(after.ref);
    if (current.get("status") !== "queued") return null;
    if ((current.get("leaseUntil") || 0) > Date.now()) {
      throw new Error("Announcement delivery is already running.");
    }
    const profile = await tx.get(teacher);
    if (profile.get("role") !== "teacher") {
      tx.update(after.ref, { status: "rejected", retryable: true });
      return null;
    }
    let ids = current.get("recipientIds");
    if (!ids) {
      const targets = after.get("targets");
      if (targets) {
        if (!Array.isArray(targets) || targets.length < 1 || targets.length > 200 ||
            targets.some(uid => typeof uid !== "string" || !uid || uid.includes("/"))) {
          tx.update(after.ref, { status: "rejected" });
          return null;
        }
        ids = [...new Set(targets)];
        const roster = teacher.collection("students");
        const assignments = await tx.getAll(...ids.map(uid => roster.doc(uid)));
        if (assignments.some(doc => !doc.exists)) {
          tx.update(after.ref, { status: "rejected" });
          return null;
        }
      } else {
        const assignments = await tx.get(teacher.collection("students").select("lessonAssignment"));
        ids = assignments.docs.filter(doc => !doc.get("lessonAssignment")).map(doc => doc.id);
        if (ids.length < 1 || ids.length > 200) {
          tx.update(after.ref, { status: "rejected", retryable: true });
          return null;
        }
      }
    }
    // Longer than the function timeout so retries never overlap delivery.
    tx.update(after.ref, { recipientIds: ids, leaseUntil: Date.now() + 10 * 60_000 });
    return ids;
  });
  if (!recipients) return;

  const results = [];
  for (let offset = 0; offset < recipients.length; offset += 10) {
    const batch = recipients.slice(offset, offset + 10);
    results.push(...await Promise.all(batch.map(async (uid) => {
      const student = db.collection("users").doc(uid);
      const inbox = student.collection("inbox").doc(inboxId);
      const delivery = await db.runTransaction(async (tx) => {
        const [profile, teacherProfile, assignment, existing, directory, discovery] = await Promise.all([
          tx.get(student), tx.get(teacher), tx.get(teacher.collection("students").doc(uid)), tx.get(inbox),
          tx.get(db.doc("directories/students")),
          tx.get(student.collection("teachers").doc(teacherUid)),
        ]);
        const members = directory.exists ? directory.get("members") : teacherProfile.get("studentDirectory");
        let allowed = profile.get("role") === "student" &&
          teacherProfile.get("role") === "teacher" && assignment.exists &&
          (!members || Object.hasOwn(members, uid));
        if (allowed && followUp) {
          const [reply, origin, original] = await tx.getAll(
            teacher.collection("announcementReplies").doc(replyTo),
            student.collection("inbox").doc(`${teacherUid}_${threadId}`),
            teacher.collection("announcements").doc(threadId));
          allowed = original.exists && uid === after.get("targets")[0] && reply.get("studentUid") === uid &&
            reply.get("announcementId") === threadId && origin.get("teacherUid") === teacherUid &&
            origin.get("threadId") == null;
        }
        if (allowed && linkKind) {
          let lessonId = linkId;
          let standalone = false;
          if (linkKind === "coursework") {
            const coursework = await tx.get(teacher.collection("coursework").doc(linkId));
            lessonId = coursework.get("lessonId");
            standalone = coursework.get("standalone") === true && !lessonId;
            allowed = (coursework.get("students") ?? []).includes(uid);
          }
          if (allowed && lessonId) {
            const lesson = await tx.get(teacher.collection("lessons").doc(lessonId));
            allowed = (lesson.get("students") ?? []).includes(uid);
          } else if (!standalone) allowed = false;
        }
        if (!allowed) return { received: Number(existing.exists), send: false };
        if (!discovery.exists) tx.create(student.collection("teachers").doc(teacherUid), {});
        if (!existing.exists) {
          const imageJpeg = after.get("imageJpeg");
          tx.create(inbox, {
            title: after.get("title"),
            body: after.get("body"),
            type: after.get("type") ?? "general",
            sentAt: after.get("sentAt"),
            teacherUid,
            teacherName: String(teacherName || teacherProfile.get("displayName") ||
              teacherProfile.get("name") || "Teacher").slice(0, 120),
            ...(followUp ? { threadId } : {}),
            ...(linkKind ? { linkKind, linkId } : {}),
            ...(typeof imageJpeg === "string" && imageJpeg.length > 0 && imageJpeg.length <= 49152 ? { imageJpeg } : {}),
          });
        }
        return { received: 1, send: true };
      });
      if (!delivery.send) return { received: delivery.received, accepted: 0, unconfirmed: 0 };
      const devices = await student.collection("devices").get();
      const outcomes = await Promise.all(devices.docs.map((device) =>
        sendToDevice(uid, inboxId, device, after.ref.collection("pushAttempts"), followUp)));
      const accepted = outcomes.filter((outcome) => outcome.status === "accepted");
      return {
        received: 1,
        accepted: accepted.length,
        unconfirmed: outcomes.length - accepted.length,
        retryable: outcomes.some((outcome) => outcome.status === "invalidToken"),
        pushSentAt: earliest(accepted.map((outcome) => outcome.sentAt)),
      };
    })));
  }

  await after.ref.update({
    status: "delivered",
    intendedRecipientCount: recipients.length,
    recipientCount: results.reduce((sum, item) => sum + item.received, 0),
    pushAccepted: results.reduce((sum, item) => sum + item.accepted, 0),
    pushUnconfirmed: results.reduce((sum, item) => sum + item.unconfirmed, 0),
    recipientsWithPush: results.filter((item) => item.accepted > 0).length,
    retryable: results.some((item) => item.retryable),
    pushSentAt: earliest(results.map((item) => item.pushSentAt)),
    leaseUntil: FieldValue.delete(),
    completedAt: FieldValue.serverTimestamp(),
  });
};

function earliest(dates) {
  return dates.filter(Boolean).reduce((first, date) => !first || date < first ? date : first, null);
}

async function sendToDevice(uid, inboxId, device, attempts, followUp) {
  if (process.env.FUNCTIONS_EMULATOR === "true") return { status: "localOnly" };
  const attemptId = createHash("sha256").update(JSON.stringify([uid, device.id])).digest("hex");
  const attempt = attempts.doc(attemptId);
  const claim = await db.runTransaction(async (tx) => {
    const [existing, current] = await Promise.all([tx.get(attempt), tx.get(device.ref)]);
    if (existing.exists && existing.get("status") !== "invalidToken") {
      return { status: existing.get("status"), sentAt: existing.get("sentAt")?.toDate() };
    }
    if (!current.exists) return { status: "removed" };
    tx.set(attempt, { status: "claimed" });
    return { token: current.get("token") };
  });
  if (!claim.token) return claim;

  let result;
  try {
    const messageId = await (messaging || getMessaging()).send({
      token: claim.token,
      data: { type: "teacher_announcement", recipientUid: uid, announcementId: inboxId,
        ...(followUp ? { conversation: "true" } : {}) },
      android: { priority: "high", ttl: 24 * 60 * 60 * 1000 },
    });
    result = { status: "accepted", sentAt: new Date(), messageId };
  } catch (error) {
    const errorCode = error.code || "unknown";
    console.error(`FCM did not accept a push (${errorCode}).`);
    result = { status: "failed", errorCode };
    if (error.code === "messaging/registration-token-not-registered" ||
        error.code === "messaging/invalid-registration-token") {
      result = { status: "invalidToken", errorCode };
      await db.runTransaction(async (tx) => {
        const current = await tx.get(device.ref);
        if (current.get("token") === claim.token) tx.delete(device.ref);
      });
    }
  }
  // Keep the claim on ambiguous failures so retries cannot send the same device a second push.
  await attempt.update(result);
  return result;
}

module.exports = { deliverAnnouncement, db, setMessaging, setAccounts };
