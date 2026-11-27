const assert = require("node:assert/strict");
const { createHash } = require("node:crypto");
const Module = require("node:module");
const project = "demo-studybuddy";
assert.match(process.env.FIRESTORE_EMULATOR_HOST ?? "", /^127\.0\.0\.1:[0-9]+$/);
process.env.GCLOUD_PROJECT = project;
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
    headers: { ...(uid ? { Authorization: `Bearer ${token(uid)}` } : {}), "Content-Type": "application/json" },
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
const bool = (booleanValue) => ({ booleanValue });
const strings = (...values) => ({ arrayValue: { values: values.map(str) } });
const serverTime = (fieldPath) => ({ fieldPath, setToServerValue: "REQUEST_TIME" });
const fieldUpdate = (path, fields) => ({
  update: { name: doc(path), fields }, updateMask: { fieldPaths: Object.keys(fields) },
});

async function main() {
  const teacher = db.doc("users/teacher");
  const student = db.doc("users/student");
  const outsider = db.doc("users/outsider");
  await Promise.all([
    teacher.set({ role: "teacher", studentDirectory: { student: { name: "Student" } } }), student.set({ role: "student" }), outsider.set({ role: "student" }),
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
  assert.equal((await request("student", "/users/teacher/lessons/lesson")).status, 403);
  const members = {
    update: { name: lesson.update.name, fields: { students: strings("student") } },
    updateMask: { fieldPaths: ["students"] },
  };
  await commit("student", [members], 403);
  await commit("otherTeacher", [members], 403);
  await commit("teacher", [{ ...members, update: { ...members.update, fields: { students: strings("outsider") } } }], 403);
  assert.equal((await request("student", "/users/teacher")).status, 403);
  assert.equal((await request("otherTeacher", "/users/teacher")).status, 403);
  assert.equal((await request(null, "/users/teacher")).status, 403);
  assert.equal((await request("teacher", "/users")).status, 403);
  assert.equal((await request("teacher", "/users/outsider")).status, 403);
  assert.equal((await request("otherTeacher", "/users/teacher/students")).status, 403);
  assert.equal((await request("student", "/users/teacher/students")).status, 403);
  const directory = (await request("teacher", "/users/teacher")).body.fields.studentDirectory.mapValue.fields;
  assert.deepEqual(Object.keys(directory), ["student"]);
  assert.equal(directory.student.mapValue.fields.name.stringValue, "Student");
  await commit("teacher", [{
    update: { name: doc("users/teacher"), fields: { studentDirectory: { mapValue: {} } } },
    updateMask: { fieldPaths: ["studentDirectory"] },
  }], 403);
  console.log("PASS: Private directory scope, cross-roster access denials and client directory writes denied");
  await commit("teacher", [members], 200);
  assert.equal((await request("student", "/users/teacher/lessons/lesson")).status, 200);
  await teacher.update({ "studentDirectory.student": FieldValue.delete() });
  assert.equal((await request("student", "/users/teacher/lessons/lesson")).status, 403);
  await teacher.update({ "studentDirectory.student": { name: "Student" } });
  assert.equal((await request("outsider", "/users/teacher/lessons/lesson")).status, 403);
  assert.equal((await request("otherTeacher", "/users/teacher/lessons/lesson")).status, 403);
  const enrollment = [
    { update: { name: doc("users/teacher/students/outsider"), fields: {} } },
    { update: { name: doc("users/outsider/teachers/teacher"), fields: {} } },
  ];
  await commit("teacher", enrollment.slice(0, 1), 403);
  await commit("student", enrollment, 403);
  await commit("teacher", enrollment, 403);
  await teacher.update({ "studentDirectory.outsider": { name: "Second student" } });
  await commit("teacher", enrollment, 200);
  assert.equal((await request("outsider", "/users/teacher/lessons/lesson")).status, 403);
  const lessonQuery = {
    structuredQuery: {
      from: [{ collectionId: "lessons" }],
      where: { fieldFilter: { field: { fieldPath: "students" }, op: "ARRAY_CONTAINS", value: str("student") } },
    },
  };
  assert.equal((await request("student", "/users/teacher:runQuery", "POST", lessonQuery)).status, 200);
  assert.equal((await request("outsider", "/users/teacher:runQuery", "POST", lessonQuery)).status, 403);
  assert.equal((await request("student", "/users/teacher/lessons")).status, 403);
  for (const type of ["assignment", "exam"]) {
    const coursework = {
      update: {
        name: doc("users/teacher/coursework/" + type),
        fields: {
          lessonId: str("lesson"), title: str("Kotlin"), body: str("Read chapter 2"), type: str(type),
          due: { timestampValue: new Date(Date.now() + 86400000).toISOString() },
          students: { arrayValue: { values: [str("student")] } },
        },
      },
    };
    await commit("student", [coursework], 403);
    await commit("teacher", [{ update: { ...coursework.update, fields: {
      ...coursework.update.fields, students: strings("outsider"),
    } } }], 403);
    await commit("teacher", [coursework], 200);
    assert.equal((await request("student", "/users/teacher/coursework/" + type)).status, 200);
    assert.equal((await request("outsider", "/users/teacher/coursework/" + type)).status, 403);
  }
  const filtered = await request("student", "/users/teacher:runQuery", "POST", {
    structuredQuery: {
      from: [{ collectionId: "coursework" }],
      where: { compositeFilter: { op: "AND", filters: [
        { fieldFilter: { field: { fieldPath: "lessonId" }, op: "EQUAL", value: str("lesson") } },
        { fieldFilter: { field: { fieldPath: "students" }, op: "ARRAY_CONTAINS", value: str("student") } },
      ] } },
    },
  });
  assert.equal(filtered.status, 200);
  assert.deepEqual(filtered.body.map((entry) => entry.document.name.split("/").pop()).sort(), ["assignment", "exam"]);
  await commit("teacher", [{ ...members, update: { ...members.update, fields: { students: strings() } } }], 200);
  assert.equal((await request("student", "/users/teacher/lessons/lesson")).status, 403);
  assert.equal((await request("student", "/users/teacher/coursework/exam")).status, 403);
  await commit("teacher", [members], 200);
  await commit("teacher", [{ delete: doc("users/teacher/students/outsider") }], 403);
  await commit("teacher", [
    { delete: doc("users/teacher/students/outsider") },
    { delete: doc("users/outsider/teachers/teacher") },
  ], 200);
  console.log("PASS: Atomic enrollment, assignment and exam writes, recipient query, access denial");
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
  const attachImage = imageJpeg => ({ ...draft, update: { ...draft.update, fields: {
    ...draft.update.fields, imageJpeg: str(imageJpeg),
  } } });
  const imageValueAtLimit = "/9j/" + "A".repeat(49148);
  await commit("teacher", [attachImage(imageValueAtLimit + "AAAA")], 403);
  await commit("teacher", [attachImage("aGVsbG8=")], 403);
  await commit("teacher", [attachImage(imageValueAtLimit)], 200);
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
  await commit("student", [fieldUpdate("users/student" + inbox, { read: bool(false) })], 200);
  assert.equal((await db.doc("users/student" + inbox).get()).get("read"), false);
  await commit("student", [markRead], 200);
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
  assert.equal((await db.doc("users/student" + inbox).get()).get("imageJpeg"), imageValueAtLimit);
  console.log("PASS: Image field size enforced, Firestore inbox copied, FCM remains data-only");

  const studentInboxPath = "users/student" + inbox;
  const otherInbox = db.doc("users/outsider" + inbox);
  await otherInbox.set({ title: "Unrelated student copy", teacherUid: "teacher" });
  const hideInbox = fieldUpdate(studentInboxPath, { hiddenFromStudentInbox: bool(true) });
  await commit("outsider", [hideInbox], 403);
  await commit("teacher", [hideInbox], 403);
  await commit("student", [fieldUpdate(otherInbox.path, hideInbox.update.fields)], 403);
  await commit("student", [fieldUpdate(studentInboxPath, { hiddenFromStudentInbox: bool(true), read: bool(false) })], 403);
  await commit("student", [hideInbox], 403);
  await commit("student", [{ delete: doc(studentInboxPath) }], 403);
  const hideHistory = fieldUpdate(path, { hiddenFromTeacherHistory: bool(true) });
  await commit("student", [hideHistory], 403);
  await commit("otherTeacher", [hideHistory], 403);
  for (const status of ["queued", "scheduled"]) {
    const pending = db.doc(path + status);
    await pending.set({ status, pushAccepted: 1 });
    await commit("teacher", [fieldUpdate(pending.path, hideHistory.update.fields)], 403);
    await pending.delete();
  }
  await commit("teacher", [hideHistory], 403);
  await commit("teacher", [{ delete: doc(path) }], 403);
  const audit = await db.doc(path).collection("pushAttempts").get();
  assert.equal(audit.size, 1);
  for (const uid of ["teacher", "student", "otherTeacher"]) {
    await commit(uid, [{ delete: doc(audit.docs[0].ref.path) }], 403);
  }
  await deliverAnnouncement.run(event);
  assert.equal(sent.length, 1);
  assert.equal((await db.doc(path).get()).get("hiddenFromTeacherHistory"), undefined);
  assert.equal((await db.doc(studentInboxPath).get()).get("hiddenFromStudentInbox"), undefined);
  assert.equal((await db.doc(studentInboxPath).get()).get("read"), true);
  assert.equal((await otherInbox.get()).get("hiddenFromStudentInbox"), undefined);
  assert.equal((await audit.docs[0].ref.get()).get("status"), "accepted");
  console.log("PASS: Former hide writes denied; original, inbox, queue and delivery audit records preserved without resend");

  const requestId = "83a06140-9e85-40a1-a663-6f9b598dc99c";
  const replyId = `student~${announcementId}~${requestId}`;
  const replyPath = `users/teacher/announcementReplies/${replyId}`;
  const reply = {
    update: { name: doc(replyPath), fields: {
      studentUid: str("student"), announcementId: str(announcementId), requestId: str(requestId), body: str("Received"),
    } },
    updateTransforms: [serverTime("createdAt")],
  };
  assert.equal((await request("student", "/" + replyPath)).status, 404);
  await commit("outsider", [reply], 403);
  await commit("teacher", [reply], 403);
  await commit("student", [{ ...reply, update: { ...reply.update, name: doc(`users/otherTeacher/announcementReplies/${replyId}`) } }], 403);
  await commit("student", [reply], 200);
  await commit("student", [reply], 403);
  await commit("student", [{ delete: doc(replyPath) }], 403);
  assert.equal((await request("teacher", "/" + replyPath)).body.fields.body.stringValue, "Received");
  assert.equal((await request("otherTeacher", "/" + replyPath)).status, 403);
  assert.equal((await request("outsider", "/" + replyPath)).status, 403);
  console.log("PASS: Reply identity, inbox association, teacher-only recipient, and immutable request deduplication");

  for (const id of ["assignment", "exam"]) {
    const progressPath = `users/student/courseworkProgress/teacher/items/${id}`;
    const progress = {
      update: { name: doc(progressPath), fields: { done: bool(true) } },
      updateTransforms: [serverTime("updatedAt")],
    };
    await commit("outsider", [progress], 403);
    await commit("teacher", [progress], 403);
    await commit("student", [progress], 200);
    assert.equal((await request("student", "/" + progressPath)).body.fields.done.booleanValue, true);
    assert.equal((await request("outsider", "/" + progressPath)).status, 403);
    assert.equal((await db.doc(`users/teacher/coursework/${id}`).get()).get("done"), undefined);
  }
  console.log("PASS: Assignment and exam completion stored separately for the authorized student");
  await otherInbox.delete();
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

  async function deliverLinked(id, linkKind, linkId, targets, expected = 200) {
    const path = "users/teacher/announcements/" + id;
    const ref = db.doc(path);
    await commit("teacher", [{ ...draft, update: { name: doc(path), fields: {
      ...draft.update.fields, linkKind: str(linkKind), linkId: str(linkId), targets: strings(...targets),
    } } }], expected);
    if (expected !== 200) return;
    const before = await ref.get();
    await commit("teacher", [{ ...queue, update: { ...queue.update, name: doc(path) } }], 200);
    await deliverAnnouncement.run({ data: { before, after: await ref.get() },
      params: { teacherUid: "teacher", announcementId: id } });
    return ref.get();
  }

  await commit("teacher", enrollment, 200);
  await deliverLinked("c".repeat(20), "coursework", "exam", ["student", "outsider"], 403);
  const linked = await deliverLinked("c".repeat(20), "coursework", "exam", ["student"]);
  assert.equal(linked.get("intendedRecipientCount"), 1);
  assert.equal(linked.get("recipientCount"), 1);
  const linkedInbox = (uid, id) => db.doc("users/" + uid + "/inbox/teacher_" + id);
  assert.equal((await linkedInbox("student", "c".repeat(20)).get()).get("linkId"), "exam");
  assert.equal((await linkedInbox("outsider", "c".repeat(20)).get()).exists, false);
  await deliverLinked("d".repeat(20), "lesson", "lesson", ["outsider"], 403);
  const differentTeacher = "users/otherTeacher/lessons/otherLesson";
  await db.doc(differentTeacher).set({ name: "Private" });
  await commit("teacher", [{ ...draft, update: {
    name: doc("users/teacher/announcements/" + "e".repeat(20)),
    fields: { ...draft.update.fields, linkKind: str("lesson"), linkId: str("otherLesson") },
  } }], 403);
  await teacher.collection("coursework").doc("exam").delete();
  assert.equal((await linkedInbox("student", "c".repeat(20)).get()).exists, true);
  assert.equal((await request("student", "/users/teacher/coursework/exam")).status, 403);
  console.log("PASS: Linked delivery excludes unassigned students, failed history counts, and retained inbox after record removal");
  const atomicId = "h".repeat(20);
  const atomicCourse = teacher.collection("coursework").doc(atomicId);
  const atomicAnnouncement = teacher.collection("announcements").doc(atomicId);
  const due = { timestampValue: new Date(Date.now() + 86_400_000).toISOString() };
  const immediate = {
    update: { name: doc(atomicAnnouncement.path), fields: {
      title: str("Atomic assignment"), body: str("Created from lesson"),
      type: str("assignment"), status: str("queued"), targets: strings("student"),
      linkKind: str("coursework"), linkId: str(atomicId), lessonId: str("lesson"), due,
    } },
    updateTransforms: [serverTime("createdAt"), serverTime("sentAt")],
  };
  const task = {
    update: { name: doc(atomicCourse.path), fields: {
      lessonId: str("lesson"), type: str("assignment"), title: str("Atomic assignment"),
      body: str("Created from lesson"), due, students: strings("student"),
    } },
    updateTransforms: [serverTime("createdAt")],
  };
  await commit("teacher", [immediate], 403);
  const beforeAtomic = await atomicAnnouncement.get();
  await commit("teacher", [task, immediate], 200);
  await deliverAnnouncement.run({ data: { before: beforeAtomic, after: await atomicAnnouncement.get() },
    params: { teacherUid: "teacher", announcementId: atomicId } });
  assert.equal((await atomicAnnouncement.get()).get("status"), "delivered");
  assert.equal((await request("student", "/users/teacher/coursework/" + atomicId)).status, 200);
  await commit("teacher", [{ delete: doc(atomicCourse.path) }], 200);
  assert.equal((await atomicAnnouncement.get()).get("lessonId"), "lesson");
  assert.equal((await linkedInbox("student", atomicId).get()).exists, true);
  console.log("PASS: Atomic coursework and Send Now, retained history after coursework deletion");
  const { drainTeacher } = require('../functions/local-sender');
  const queuedRef = teacher.collection('announcements').doc('f'.repeat(20));
  await queuedRef.set({title:'Free sender',body:'Recover queued work after startup',type:'general',status:'queued',sentAt:new Date(),targets:['student']});
  assert.equal(await drainTeacher(await teacher.get()), 1);
  assert.equal((await queuedRef.get()).get('status'),'delivered');
  assert.equal((await student.collection('inbox').doc('teacher_'+'f'.repeat(20)).get()).exists,true);
  assert.equal(await drainTeacher(await teacher.get()),0);
  await queuedRef.update({status:'queued',leaseUntil:Date.now()+60000});
  assert.equal(await drainTeacher(await teacher.get()),0);
  await queuedRef.update({leaseUntil:Date.now()-1});
  assert.equal(await drainTeacher(await teacher.get()),1);
  const scheduled = teacher.collection("announcements").doc("g".repeat(20));
  await commit("teacher", [{
    ...draft, update: { name: doc(scheduled.path), fields: {
      ...draft.update.fields, status: str("scheduled"), targets: strings("student"),
      scheduledFor: { timestampValue: new Date(Date.now() + 60_000).toISOString() },
    } },
  }], 200);
  assert.equal(await drainTeacher(await teacher.get()), 0);
  assert.equal((await scheduled.get()).get("status"), "scheduled");
  await scheduled.update({ scheduledFor: new Date(Date.now() - 1000) });
  assert.equal(await drainTeacher(await teacher.get()), 1);
  assert.equal((await scheduled.get()).get("status"), "delivered");
  assert.equal((await student.collection("inbox").doc("teacher_" + scheduled.id).get()).exists, true);
  assert.equal(await drainTeacher(await teacher.get()), 0);
  console.log("PASS: Future send held, due send processed once (FCM mocked)");
  console.log('PASS: Free worker drains queued work, skips active leases, recovers expired leases and avoids replay');
  if (process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    const auth = rootRequire("firebase-admin/auth").getAuth();
    const { syncStudentDirectory } = require("../functions/student-directory");
    const directoryRef = db.doc("directories/students");
    await auth.createUser({ uid: "student", email: "student@example.test", displayName: "Current Student" });
    await auth.createUser({ uid: "teacher", email: "teacher@example.test", displayName: "Teacher" });
    await auth.createUser({ uid: "unclassified", email: "unclassified@example.test" });
    await syncStudentDirectory(db, auth);
    assert.deepEqual((await directoryRef.get()).get("members"), {
      student: { name: "Current Student", email: "student@example.test" },
    });
    const directoryTime = (await directoryRef.get()).updateTime;
    await syncStudentDirectory(db, auth);
    assert.ok(directoryTime.isEqual((await directoryRef.get()).updateTime));
    assert.equal((await request("teacher", "/directories/students")).status, 200);
    assert.equal((await request("otherTeacher", "/directories/students")).status, 200);
    assert.equal((await request("student", "/directories/students")).status, 403);
    assert.equal((await request(null, "/directories/students")).status, 403);
    await commit("teacher", [{ delete: doc("directories/students") }], 403);

    const newcomer = "newStudent";
    await auth.createUser({ uid: newcomer, email: "new@example.test" });
    await db.doc("users/" + newcomer).set({ role: "student", name: "New Student" });
    await syncStudentDirectory(db, auth);
    assert.deepEqual((await directoryRef.get()).get("members")[newcomer], {
      name: "New Student", email: "new@example.test",
    });
    const newEnrollment = [
      { update: { name: doc("users/teacher/students/" + newcomer), fields: { lessonAssignment: { booleanValue: true } } } },
      { update: { name: doc("users/" + newcomer + "/teachers/teacher"), fields: {} } },
    ];
    await commit("teacher", newEnrollment.slice(0, 1), 403);
    await commit("student", newEnrollment, 403);
    await commit("teacher", newEnrollment, 200);
    const lessonPath = "/users/teacher/lessons/lesson";
    assert.equal((await request(newcomer, lessonPath)).status, 403);
    await commit("teacher", [{
      update: { name: doc(lessonPath.substring(1)), fields: { students: strings("student", newcomer) } },
      updateMask: { fieldPaths: ["students"] },
    }], 200);
    assert.equal((await request(newcomer, lessonPath)).status, 200);
    assert.equal((await request(newcomer, "/users/" + newcomer + "/teachers")).status, 200);
    const recipientsInbox = db.collection("users").doc(newcomer).collection("inbox");
    for (const [id, targeting] of [["i".repeat(20), { targets: [newcomer] }], ["j".repeat(20), {}]]) {
      await teacher.collection("announcements").doc(id).set({
        title: "Directory delivery", body: "Regression check", type: "general",
        status: "queued", sentAt: new Date(), ...targeting,
      });
      assert.equal(await drainTeacher(await teacher.get()), 1);
      assert.equal((await recipientsInbox.doc("teacher_" + id).get()).exists, !!targeting.targets);
    }
    await auth.updateUser(newcomer, { disabled: true });
    await syncStudentDirectory(db, auth);
    assert.equal(Object.hasOwn((await directoryRef.get()).get("members"), newcomer), false);
    assert.equal((await request(newcomer, lessonPath)).status, 403);
    console.log("PASS: Auth directory sync, teacher-only access, new students, lesson assignment and revoked access");
  }
}
main().catch((error) => { console.error(error); process.exitCode = 1; });
