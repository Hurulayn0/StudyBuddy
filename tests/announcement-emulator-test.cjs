const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const Module = require("node:module");
const rootRequire = Module.createRequire(require("node:path").resolve("functions/package.json"));
const { getFirestore, FieldValue } = rootRequire("firebase-admin/firestore");
const messagingPath = rootRequire.resolve("firebase-admin/messaging");
rootRequire("firebase-admin/messaging");
const sent = [];
require.cache[messagingPath].exports = { getMessaging: () => ({ send: async (message) => {
  sent.push(message);
  return "mock-message";
} }) };
const { deliverAnnouncement } = require("../functions");
const db = getFirestore();
const project = "demo-studybuddy";
const base = `http://${process.env.FIRESTORE_EMULATOR_HOST}/v1/projects/${project}/databases/(default)/documents`;
const enc = (object) => Buffer.from(JSON.stringify(object)).toString("base64url");
function token(uid) {
  const now = Math.floor(Date.now() / 1000);
  return `${enc({ alg: "none", typ: "JWT" })}.${enc({
    sub: uid, user_id: uid, iat: now, exp: now + 3600, aud: project,
    iss: `https://securetoken.google.com/${project}`,
    firebase: { sign_in_provider: "password" },
  })}.`;
}
async function request(uid, path, method = "GET", body) {
  const response = await fetch(base + path, {
    method,
    headers: { Authorization: `Bearer ${token(uid)}`, "Content-Type": "application/json" },
    body: body ? JSON.stringify(body) : undefined,
  });
  return { status: response.status, body: await response.json() };
}
async function commit(uid, writes, status) {
  const response = await request(uid, ":commit", "POST", { writes });
  assert.equal(response.status, status, JSON.stringify(response.body));
}
const doc = (path) => `projects/${project}/databases/(default)/documents/${path}`;
const str = (stringValue) => ({ stringValue });
const serverTime = (fieldPath) => ({ fieldPath, setToServerValue: "REQUEST_TIME" });

async function main() {
  assert.ok(process.env.FIRESTORE_EMULATOR_HOST);
  const teacher = db.doc("users/teacher");
  const student = db.doc("users/student");
  const outsider = db.doc("users/outsider");
  await Promise.all([
    teacher.set({ role: "teacher" }), student.set({ role: "student" }), outsider.set({ role: "student" }),
    db.doc("users/otherTeacher").set({ role: "teacher" }),
    teacher.collection("students").doc("student").set({}),
    // An assigned account with a non-student role is also excluded.
    teacher.collection("students").doc("teacher").set({}),
  ]);

  const announcementId = "a".repeat(20);
  const lesson = {
    update: {
      name: doc("users/teacher/lessons/lesson"),
      fields: {
        name: str("Mobile development"), teacher: str("Teacher"), room: str("B101"),
        start: { integerValue: "1000" }, end: { integerValue: "2000" },
      },
    },
  };
  await commit("student", [lesson], 403);
  await commit("otherTeacher", [lesson], 403);
  await commit("teacher", [lesson], 200);
  assert.equal((await request("student", "/users/teacher/lessons/lesson")).status, 200);
  assert.equal((await request("outsider", "/users/teacher/lessons/lesson")).status, 403);
  assert.equal((await request("otherTeacher", "/users/teacher/lessons/lesson")).status, 403);
  const path = `users/teacher/announcements/${announcementId}`;
  const draft = {
    update: {
      name: doc(path),
      fields: { title: str("Exam"), body: str("Monday"), status: str("draft"), type: str("exam") },
    },
    currentDocument: { exists: false },
    updateTransforms: [serverTime("createdAt")],
  };
  const queue = {
    update: { name: doc(path), fields: { status: str("queued") } },
    updateMask: { fieldPaths: ["status"] },
    updateTransforms: [serverTime("sentAt")],
  };
  const device = {
    update: { name: doc("users/student/devices/device"), fields: { token: str("fake") } },
    updateTransforms: [serverTime("updatedAt")],
  };
  await commit("student", [{
    update: { name: doc("users/student"), fields: { role: str("teacher") } },
  }], 403);
  await commit("student", [draft], 403);
  await commit("teacher", [{
    ...draft, update: { ...draft.update, fields: { ...draft.update.fields, type: str("invalid") } },
  }], 403);
  await commit("teacher", [draft], 200);
  assert.equal((await request("otherTeacher", "/" + path)).status, 403);
  assert.equal((await request("otherTeacher", "/users/teacher/announcements")).status, 403);
  const before = await db.doc(path).get();
  await commit("student", [queue], 403);
  await commit("teacher", [queue], 200);
  await commit("teacher", [queue], 403);
  await commit("outsider", [device], 403);
  await commit("student", [device], 200);
  assert.equal((await request("teacher", "/users/student/devices/device")).status, 403);
  const after = await db.doc(path).get();

  const event = { data: { before, after }, params: { teacherUid: "teacher", announcementId } };
  await Promise.allSettled([deliverAnnouncement.run(event), deliverAnnouncement.run(event)]);
  await deliverAnnouncement.run(event);
  const inbox = `/inbox/teacher_${announcementId}`;
  assert.equal((await request("student", "/users/student" + inbox)).status, 200);
  const markRead = {
    update: { name: doc("users/student" + inbox), fields: { read: { booleanValue: true } } },
    updateMask: { fieldPaths: ["read"] },
  };
  await commit("outsider", [markRead], 403);
  await commit("student", [markRead], 200);
  assert.equal((await db.doc("users/student" + inbox).get()).get("read"), true);
  await commit("student", [{
    update: { name: doc("users/student" + inbox), fields: { title: str("Changed") } },
    updateMask: { fieldPaths: ["title"] },
  }], 403);
  assert.equal((await request("outsider", "/users/student" + inbox)).status, 403);
  assert.equal((await db.doc("users/outsider" + inbox).get()).exists, false);
  assert.equal((await db.doc("users/teacher" + inbox).get()).exists, false);
  const history = await db.doc(path).get();
  assert.equal(history.get("status"), "delivered");
  assert.equal(history.get("recipientsWithPush"), 1);
  assert.ok(history.get("pushSentAt").toDate() <= history.get("completedAt").toDate());
  assert.equal((await db.doc("users/student" + inbox).get()).get("type"), "exam");
  assert.equal(sent.length, 1);
  assert.deepEqual(sent[0].data, { type: "teacher_announcement", recipientUid: "student", announcementId: "teacher_" + announcementId });
  await commit("student", [{ delete: doc("users/student/devices/device") }], 200);
  assert.equal((await db.doc("users/student/devices/device").get()).exists, false);

  const legacyId = "b".repeat(20);
  const legacyPath = "users/teacher/announcements/" + legacyId;
  const { type, ...legacyFields } = draft.update.fields;
  await commit("teacher", [{
    ...draft, update: { name: doc(legacyPath), fields: legacyFields },
  }], 200);
  const legacyBefore = await db.doc(legacyPath).get();
  await commit("teacher", [{
    ...queue, update: { ...queue.update, name: doc(legacyPath) },
  }], 200);
  await deliverAnnouncement.run({
    data: { before: legacyBefore, after: await db.doc(legacyPath).get() },
    params: { teacherUid: "teacher", announcementId: legacyId },
  });
  const inboxOnly = await db.doc(legacyPath).get();
  assert.equal(inboxOnly.get("recipientCount"), 1);
  assert.equal(inboxOnly.get("pushSentAt"), null);
  assert.equal(inboxOnly.get("recipientsWithPush"), 0);
  assert.equal((await db.doc("users/student/inbox/teacher_" + legacyId).get()).get("type"), "general");
  assert.equal(sent.length, 1);
  console.log("PASS: Firestore authorization, delivery, replay deduplication, and device cleanup (FCM mocked)");
}
main().catch((error) => { console.error(error); process.exitCode = 1; });
