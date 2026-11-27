// Run after seed-device-emulator.cjs in a fresh demo-studybuddy emulator pair.
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { drainQueue, fcmSender } from '../cloudflare-worker/src/delivery.mjs';
import { directoryAccounts } from '../cloudflare-worker/src/directory.mjs';
import { Firestore } from '../cloudflare-worker/src/firestore.mjs';
import { GoogleRequests } from '../cloudflare-worker/src/google.mjs';

const { FIRESTORE_EMULATOR_HOST: firestoreHost, FIREBASE_AUTH_EMULATOR_HOST: authHost } = process.env;
for (const host of [firestoreHost, authHost]) assert.match(host ?? '', /^127\.0\.0\.1:[0-9]+$/);
const project = 'demo-studybuddy';
const testStudent = 'device_student';
const testToken = 'image-home-selected-only';
const emulatorOwner = 'owner';
const req = createRequire(new URL('../functions/package.json', import.meta.url));
req('firebase-admin/app').initializeApp({ projectId: project });
const admin = req('firebase-admin/firestore').getFirestore();
await Promise.all([
  admin.doc('users/device_teacher/lessons/device_course').update({ students: [testStudent] }),
  admin.doc('users/device_teacher/students/device_second_student').set({}),
  admin.doc(`users/${testStudent}/devices/image-home-fixture`).set({ token: testToken }),
]);
await admin.terminate();

const sent = new Set();
const transport = async (url, init) => {
  const address = new URL(url);
  if (address.hostname === 'identitytoolkit.googleapis.com') {
    return fetch(`http://${authHost}/identitytoolkit.googleapis.com${address.pathname}${address.search}`, init);
  }
  if (address.host === firestoreHost) return fetch(url, init);
  assert.equal(address.hostname, 'fcm.googleapis.com');
  const { message } = JSON.parse(init.body);
  assert.equal(message.data.type, 'teacher_announcement');
  assert.equal(message.data.recipientUid, testStudent);
  assert.equal(message.token, testToken);
  assert.equal(message.data.imageJpeg, undefined);
  assert.ok(!sent.has(message.data.announcementId), 'Duplicate send');
  sent.add(message.data.announcementId);
  console.log(`Mock FCM accepted selected student notice ${sent.size}`);
  return Response.json({ name: `projects/${project}/messages/local-${sent.size}` });
};

console.log('Local Worker queue ready for ImageReplyHomeTest');
while (true) {
  const db = new Firestore(new GoogleRequests(transport), project, emulatorOwner, `http://${firestoreHost}`);
  const result = await drainQueue(db, {
    accounts: directoryAccounts(db.requests, project, emulatorOwner),
    send: fcmSender(db.requests, project, emulatorOwner),
  });
  assert.equal(result.failed, 0);
  await new Promise(resolve => setTimeout(resolve, 2000));
}
