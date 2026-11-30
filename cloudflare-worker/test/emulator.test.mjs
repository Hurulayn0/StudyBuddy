import assert from "node:assert/strict";
import { createRequire } from "node:module";
import { test } from "node:test";
import { drainQueue, fcmSender } from "../src/delivery.mjs";
import { directoryAccounts, syncDirectory } from "../src/directory.mjs";
import { create, Firestore } from "../src/firestore.mjs";
import { GoogleRequests, hash } from "../src/google.mjs";

const project = "demo-studybuddy";
const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
const local = [firestoreHost, authHost].every(host => /^127\.0\.0\.1:\d+$/.test(host ?? ""));
const require = createRequire(new URL("../../functions/package.json", import.meta.url));

test("cloud queue against Firestore and Auth emulators with FCM transport mocked", { skip: !local }, async () => {
  const { initializeApp, deleteApp } = require("firebase-admin/app");
  const { getFirestore } = require("firebase-admin/firestore");
  const { getAuth } = require("firebase-admin/auth");
  const app = initializeApp({ projectId: project });
  const admin = getFirestore(app);
  const auth = getAuth(app);
  const suffix = crypto.randomUUID().replaceAll("-", "").slice(0, 10);
  const teacher = "cfTeacher" + suffix;
  const student = "cfStudent" + suffix;
  const second = "cfSecond" + suffix;
  const denied = "cfDenied" + suffix;
  const queue = admin.collection(`users/${teacher}/announcements`);
  const now = Date.now();
  const inbox = (uid, id) => admin.doc(`users/${uid}/inbox/${teacher}_${id}`);
  const sends = [];
  let failFinalCommit = false;
  let rotateTokenAfterFailure = false;
  const transport = async (url, init) => {
    const address = new URL(url);
    if (address.hostname === "identitytoolkit.googleapis.com") {
      return fetch(`http://${authHost}/identitytoolkit.googleapis.com` + address.pathname, init);
    }
    if (address.host === firestoreHost) {
      const body = JSON.parse(init.body);
      if (failFinalCommit && address.pathname.endsWith(":commit") &&
          body.writes?.[0]?.update?.fields?.status?.stringValue === "delivered") {
        failFinalCommit = false;
        throw new Error("Connection lost after FCM");
      }
      return fetch(url, init);
    }
    assert.equal(address.hostname, "fcm.googleapis.com", "No non-test service calls allowed");
    const { message } = JSON.parse(init.body);
    assert.equal(message.notification, undefined);
    sends.push(message);
    if (message.token === "unregistered") {
      if (rotateTokenAfterFailure) {
        await admin.doc(`users/${second}/devices/rotation`).update({ token: "refreshed" });
      }
      return Response.json({ error: { status: "NOT_FOUND", details: [{
        "@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", errorCode: "UNREGISTERED",
      }] } }, { status: 404 });
    }
    if (message.token === "unconfirmed") throw new Error("Connection lost");
    return Response.json({ name: `projects/${project}/messages/${sends.length}` });
  };
  const client = () => new Firestore(new GoogleRequests(transport), project, "owner", `http://${firestoreHost}`);
  const poll = async at => {
    const db = client();
    const result = await drainQueue(db, {
      now: at ?? Date.now(), accounts: directoryAccounts(db.requests, project, "owner"),
      send: fcmSender(db.requests, project, "owner"), log: { error() {} },
    });
    assert.ok(db.requests.used <= 48);
    return result;
  };
  const seed = (prefix, fields) => {
    const id = (prefix + suffix).padEnd(20, "x");
    return queue.doc(id).create({ title: "Cloud smoke test", body: "Disposable emulator fixture",
      type: "general", createdAt: new Date(), ...fields }).then(() => id);
  };
  const result = async id => (await queue.doc(id).get()).data();
  try {
    const email = teacher.toLowerCase() + "@example.test";
    const password = "EmulatorFixture123!";
    await auth.createUser({ uid: teacher, email, password });
    await admin.doc(`users/${teacher}`).set({ role: "teacher" });
    for (const uid of [student, second, denied]) {
      await auth.createUser({ uid, email: uid.toLowerCase() + "@example.test", disabled: uid === denied });
      await admin.doc(`users/${uid}`).set({ role: "student", displayName: "Cloud student" });
      await admin.doc(`users/${teacher}/students/${uid}`).set({});
    }
    const directory = client();
    await syncDirectory(directory, directoryAccounts(directory.requests, project, "owner"));
    const directoryRef = admin.doc("directories/students");
    const snapshot = await directoryRef.get();
    assert.equal(snapshot.get("members")[student].name, "Cloud student");
    assert.equal(Object.hasOwn(snapshot.get("members"), denied), false);
    const unchangedDirectory = client();
    await syncDirectory(unchangedDirectory, directoryAccounts(unchangedDirectory.requests, project, "owner"));
    assert.ok(snapshot.updateTime.isEqual((await directoryRef.get()).updateTime), "No unchanged directory write");

    for (const [id, token] of [["alpha", "active"], ["omega", "active"], ["d1", "one"], ["d2", "two"], ["d3", "three"]]) {
      await admin.doc(`users/${student}/devices/${id}`).set({ token });
    }
    await admin.doc(`users/${second}/devices/rotation`).set({ token: "unregistered" });
    await admin.doc(`users/${denied}/devices/private`).set({ token: "must-not-send" });
    const imageJpeg = "/9j/" + "A".repeat(49148);
    const immediate = await seed("now", { status: "queued", sentAt: new Date(now), targets: [student, second, denied], imageJpeg });
    const future = await seed("future", { status: "scheduled", scheduledFor: new Date(now + 600_000), targets: [second] });
    rotateTokenAfterFailure = true;
    const start = Date.now();
    const parallel = await Promise.all([poll(), poll()]);
    assert.equal(parallel.reduce((total, item) => total + item.failed, 0), 0);
    while ((await result(immediate)).status === "queued" && Date.now() - start < 20_000) await poll();
    const terminal = await result(immediate);
    assert.equal(terminal.status, "delivered");
    assert.equal(terminal.intendedRecipientCount, 3);
    assert.equal(terminal.recipientCount, 2);
    assert.equal(terminal.recipientsWithPush, 1);
    assert.equal(terminal.pushAccepted, 4);
    assert.equal(terminal.pushUnconfirmed, 1);
    assert.deepEqual(terminal.pushErrors, { UNREGISTERED: 1, RECIPIENT_NOT_AUTHORIZED: 1 });
    assert.equal(terminal.retryable, true);
    assert.equal(sends.filter(message => message.token === "active").length, 1);
    assert.equal(sends.some(message => message.token === "must-not-send"), false);
    assert.equal((await inbox(student, immediate).get()).get("imageJpeg"), imageJpeg);
    assert.ok(sends.every(message => !Object.hasOwn(message.data, "imageJpeg")));
    assert.equal((await inbox(denied, immediate).get()).exists, false);
    assert.equal((await admin.doc(`users/${second}/devices/rotation`).get()).get("token"), "refreshed");
    assert.equal((await result(future)).status, "scheduled");

    const sendsBeforeRetry = sends.length;
    await queue.doc(immediate).update({ status: "queued", sentAt: new Date() });
    await poll();
    while ((await result(immediate)).status === "queued" && Date.now() - start < 20_000) await poll();
    assert.deepEqual(sends.slice(sendsBeforeRetry).map(message => message.token), ["refreshed"]);
    assert.equal((await result(immediate)).recipientsWithPush, 2);

    const due = new Date(Date.now() - 3000);
    await queue.doc(future).update({ scheduledFor: due });
    await poll();
    const scheduled = await result(future);
    assert.equal(scheduled.status, "delivered");
    assert.ok(scheduled.sentAt.toMillis() >= due.getTime());
    assert.equal((await inbox(second, future).get()).exists, true);
    assert.equal((await inbox(second, future).get()).get("imageJpeg"), undefined);
    console.log(`Emulator schedule: ${scheduled.pushSentAt.toMillis() - due.getTime()} ms from supplied due time to mock FCM acceptance`);

    const course = "testCourse";
    const lesson = "testLesson";
    await admin.doc(`users/${teacher}/coursework/${course}`).set({ lessonId: lesson, students: [second] });
    await admin.doc(`users/${teacher}/lessons/${lesson}`).set({ students: [] });
    const withdrawn = await seed("withdrawn", { status: "scheduled", scheduledFor: due, targets: [second],
      linkKind: "coursework", linkId: course });
    await poll();
    assert.equal((await result(withdrawn)).recipientCount, 0);
    assert.equal((await inbox(second, withdrawn).get()).exists, false);
    await admin.doc(`users/${teacher}/lessons/${lesson}`).update({ students: [second] });
    const linked = await seed("linked", { status: "scheduled", scheduledFor: due, targets: [second],
      linkKind: "coursework", linkId: course });
    await poll();
    const linkedNotice = await inbox(second, linked).get();
    assert.equal(linkedNotice.get("linkId"), course);
    assert.equal(typeof linkedNotice.get("teacherName"), "string");

    const requestId = crypto.randomUUID();
    const replyTo = `${second}~${future}~${requestId}`;
    await admin.doc(`users/${teacher}/announcementReplies/${replyTo}`).create({
      studentUid: second, announcementId: future, requestId, body: "Real student reply", createdAt: new Date(),
    });
    const wrongTarget = await seed("wrong", { status: "queued", sentAt: new Date(), targets: [student],
      threadId: future, replyTo });
    const beforeFollowUp = sends.length;
    await poll();
    assert.equal((await result(wrongTarget)).recipientCount, 0);
    assert.equal((await inbox(student, wrongTarget).get()).exists, false);
    assert.equal(sends.length, beforeFollowUp);
    const followUp = await seed("followup", { status: "queued", sentAt: new Date(), targets: [second],
      threadId: future, replyTo });
    await poll();
    const deliveredReply = await inbox(second, followUp).get();
    assert.equal(deliveredReply.get("threadId"), future);
    assert.equal(typeof deliveredReply.get("teacherName"), "string");
    assert.equal(deliveredReply.get("replyTo"), undefined);
    assert.equal((await inbox(student, followUp).get()).exists, false);
    assert.deepEqual(sends.slice(beforeFollowUp).map(message => message.data), [{
      type: "teacher_announcement", recipientUid: second, announcementId: `${teacher}_${followUp}`, conversation: "true",
    }]);
    await poll();
    assert.equal(sends.length, beforeFollowUp + 1);
    await queue.doc(future).delete();
    const deletedRootFollowUp = await seed("gone", { status: "queued", sentAt: new Date(), targets: [second],
      threadId: future, replyTo });
    await poll();
    assert.equal((await result(deletedRootFollowUp)).recipientCount, 0);
    assert.equal((await inbox(second, deletedRootFollowUp).get()).exists, false);
    assert.equal(sends.length, beforeFollowUp + 1);

    const crashed = await seed("crash", { status: "queued", sentAt: new Date(), targets: [second] });
    failFinalCommit = true;
    assert.equal((await poll()).failed, 1);
    assert.equal((await result(crashed)).status, "queued");
    const beforeRecovery = sends.length;
    await queue.doc(crashed).update({ leaseUntil: Date.now() - 1 });
    await poll();
    assert.equal(sends.length, beforeRecovery);
    assert.deepEqual((await result(crashed)).pushErrors, { RESULT_NOT_RECORDED: 1 });
    const attemptId = await hash(JSON.stringify([second, "rotation"]));
    assert.equal((await queue.doc(crashed).collection("pushAttempts").doc(attemptId).get()).get("status"), "unknown");

    await admin.doc(`users/${second}/devices/rotation`).update({ token: "unconfirmed" });
    const network = await seed("network", { status: "queued", sentAt: new Date(), targets: [second] });
    await poll();
    assert.deepEqual((await result(network)).pushErrors, { TRANSPORT_UNKNOWN: 1 });

    await admin.doc(`users/${second}/devices/rotation`).update({ token: "refreshed" });
    const signIn = await fetch(`http://${authHost}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=demo-studybuddy`, {
      method: "POST", headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ email, password, returnSecureToken: true }),
    });
    assert.equal(signIn.status, 200);
    const signedIn = await signIn.json();
    const teacherClient = new Firestore(new GoogleRequests(), project, signedIn.idToken, `http://${firestoreHost}`);
    const sendNow = ("sendNow" + suffix).padEnd(20, "x");
    const sendNowPath = teacherClient.name(`users/${teacher}/announcements/${sendNow}`);
    await teacherClient.commit([create(sendNowPath, {
      title: "Authenticated Send Now", body: "Teacher client queued this announcement",
      type: "general", status: "queued", targets: [second],
    }, ["createdAt", "sentAt"])]);
    const queuedAt = (await result(sendNow)).sentAt.toMillis();
    await poll();
    const sentNow = await result(sendNow);
    assert.equal(sentNow.status, "delivered");
    assert.equal(sentNow.pushAccepted, 1);
    assert.equal((await inbox(second, sendNow).get()).get("title"), "Authenticated Send Now");
    console.log(`Emulator Send Now: ${sentNow.pushSentAt.toMillis() - queuedAt} ms from queue write to mock FCM acceptance`);

    await admin.doc(`users/${teacher}`).update({ role: "student" });
    const forbidden = await seed("forbidden", { status: "queued", sentAt: new Date(), targets: [second] });
    await poll();
    assert.equal((await result(forbidden)).deliveryError, "TEACHER_NOT_AUTHORIZED");
  } finally {
    for (const uid of [teacher, student, second, denied]) await admin.recursiveDelete(admin.doc(`users/${uid}`));
    for (const uid of [teacher, student, second, denied]) await auth.deleteUser(uid).catch(() => {});
    const directory = client();
    await syncDirectory(directory, directoryAccounts(directory.requests, project, "owner")).catch(() => {});
    await deleteApp(app);
  }
});
