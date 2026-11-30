// Only disposable accounts on the local Firestore and Auth emulators.
const assert = require('node:assert/strict');
const { createRequire } = require('node:module');
const { resolve } = require('node:path');
const firestoreHost = process.env.FIRESTORE_EMULATOR_HOST;
const authHost = process.env.FIREBASE_AUTH_EMULATOR_HOST;
for (const host of [firestoreHost, authHost]) assert.match(host ?? '', /^127\.0\.0\.1:[0-9]+$/);
const project = 'demo-studybuddy';
const documents = `projects/${project}/databases/(default)/documents`;
const api = `http://${firestoreHost}/v1/${documents}`;
const admin = createRequire(resolve('functions/package.json'));
admin('firebase-admin/app').initializeApp({ projectId: project });
const db = admin('firebase-admin/firestore').getFirestore();
const auth = admin('firebase-admin/auth').getAuth();
const string = stringValue => ({ stringValue });
const serverTime = fieldPath => ({ fieldPath, setToServerValue: 'REQUEST_TIME' });

async function fixture(uid, role) {
  const email = `${uid}@example.test`;
  const password = 'LocalRulesFixture123!';
  await auth.createUser({ uid, email, password });
  await db.doc(`users/${uid}`).set({ role });
  const session = await fetch(`http://${authHost}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=${project}`, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ email, password, returnSecureToken: true }),
  });
  assert.equal(session.status, 200);
  return (await session.json()).idToken;
}

async function request(token, path, expected, body) {
  const response = await fetch(`${api}${path}`, {
    method: body ? 'POST' : 'GET',
    headers: { Authorization: `Bearer ${token}`, 'Content-Type': 'application/json' },
    body: body ? JSON.stringify(body) : undefined,
  });
  assert.equal(response.status, expected, path);
  return response.json();
}

async function main() {
  const suffix = require('node:crypto').randomBytes(4).toString('hex');
  const teacher = `mediaTeacher${suffix}`, student = `mediaStudent${suffix}`;
  const [teacherToken, studentToken, otherTeacherToken, otherStudentToken] = await Promise.all([
    fixture(teacher, 'teacher'), fixture(student, 'student'),
    fixture(`otherTeacher${suffix}`, 'teacher'), fixture(`otherStudent${suffix}`, 'student'),
  ]);
  await db.doc('directories/students').set({ members: { [student]: { name: 'Local fixture' } } }, { merge: true });
  const announcementId = `${suffix}ImageNotice1`;
  assert.equal(announcementId.length, 20);
  const announcement = `users/${teacher}/announcements/${announcementId}`;
  const boundedHeader = '/9j/' + 'A'.repeat(49148);
  const draft = (image, target = student) => ({
    update: { name: `${documents}/${announcement}`, fields: {
      title: string('Local attachment'), body: string('Local test'), type: string('general'), status: string('draft'),
      targets: { arrayValue: { values: [string(target)] } }, imageJpeg: string(image),
    } },
    currentDocument: { exists: false }, updateTransforms: [serverTime('createdAt')],
  });
  const commit = (token, write, status) => request(token, ':commit', status, { writes: [write] });
  await commit(teacherToken, draft(boundedHeader + 'AAAA'), 403);
  await commit(teacherToken, draft('aGVsbG8='), 403);
  await commit(teacherToken, draft('/9j/@@=='), 403);
  await commit(teacherToken, draft(boundedHeader, 'unknown-student'), 403);
  await commit(otherTeacherToken, draft(boundedHeader), 403);
  await commit(studentToken, draft(boundedHeader), 403);
  await commit(teacherToken, draft(boundedHeader), 200);

  const requestId = '299e55a6-5134-4fa2-bfd8-e3c5e1be6346';
  const replyId = `${student}~${announcementId}~${requestId}`;
  const replyPath = `users/${teacher}/announcementReplies/${replyId}`;
  const reply = { update: { name: `${documents}/${replyPath}`, fields: {
    studentUid: string(student), announcementId: string(announcementId), requestId: string(requestId), body: string('Verified response'),
  } }, updateTransforms: [serverTime('createdAt')] };
  await request(studentToken, `/${replyPath}`, 404);
  await commit(studentToken, reply, 403);
  await db.doc(`users/${student}/inbox/${teacher}_${announcementId}`).set({ teacherUid: teacher });
  await commit(otherStudentToken, reply, 403);
  await commit(studentToken, reply, 200);
  await commit(studentToken, reply, 403);
  const modifiedReply = { ...reply, update: {
    ...reply.update, fields: { ...reply.update.fields, body: string('Changed after sending') },
  } };
  await commit(studentToken, modifiedReply, 403);
  await commit(studentToken, { delete: `${documents}/${replyPath}` }, 403);
  await request(otherTeacherToken, `/${replyPath}`, 403);
  await request(otherStudentToken, `/${replyPath}`, 403);
  const query = { structuredQuery: { from: [{ collectionId: 'announcementReplies' }],
    orderBy: [{ field: { fieldPath: 'createdAt' }, direction: 'DESCENDING' }], limit: 30 } };
  await request(studentToken, `/users/${teacher}:runQuery`, 403, query);
  await request(otherTeacherToken, `/users/${teacher}:runQuery`, 403, query);
  const response = (await request(teacherToken, `/users/${teacher}:runQuery`, 200, query)).filter(row => row.document);
  assert.equal(response.length, 1);
  assert.equal(response[0].document.fields.body.stringValue, 'Verified response');
  assert.ok(response[0].document.fields.createdAt.timestampValue);
  const equal = (fieldPath, value) => ({ fieldFilter: { field: { fieldPath }, op: 'EQUAL', value: string(value) } });
  const history = owner => ({ structuredQuery: { ...query.structuredQuery, limit: 12,
    where: { compositeFilter: { op: 'AND', filters: [
      equal('studentUid', owner), equal('announcementId', announcementId),
    ] } },
  } });
  const otherStudent = `otherStudent${suffix}`;
  const own = await request(studentToken, `/users/${teacher}:runQuery`, 200, history(student));
  assert.equal(own.filter(row => row.document).length, 1);
  const screenQuery = { structuredQuery: { from: query.structuredQuery.from, where: history(student).structuredQuery.where } };
  assert.equal((await request(studentToken, `/users/${teacher}:runQuery`, 200, screenQuery))
    .filter(row => row.document).length, 1);
  await request(otherStudentToken, `/users/${teacher}:runQuery`, 403, history(student));
  await request(studentToken, `/users/${teacher}:runQuery`, 403, history(otherStudent));

  await db.doc(`users/${teacher}/students/${student}`).set({});
  await db.doc('directories/students').set({ members: { [otherStudent]: { name: 'Other student' } } }, { merge: true });
  const followUp = (targets, source = replyId, thread = announcementId) => ({
    update: { name: `${documents}/users/${teacher}/announcements/FollowUp123456789012`, fields: {
      title: string('Local attachment'), body: string('Teacher follow-up'), type: string('general'), status: string('queued'),
      replyTo: string(source), threadId: string(thread), targets: { arrayValue: { values: targets.map(string) } },
    } }, currentDocument: { exists: false }, updateTransforms: [serverTime('createdAt'), serverTime('sentAt')],
  });
  await commit(teacherToken, followUp([otherStudent]), 403);
  await commit(teacherToken, followUp([student, otherStudent]), 403);
  await commit(teacherToken, followUp([student], replyId, 'differentThread'), 403);
  await commit(teacherToken, followUp([student], replyId.replace(requestId, '00000000-0000-0000-0000-000000000000')), 403);
  await commit(studentToken, followUp([student]), 403);
  await commit(otherTeacherToken, followUp([student]), 403);
  const rootReceipt = db.doc(`users/${student}/inbox/${teacher}_${announcementId}`);
  await rootReceipt.delete();
  await commit(teacherToken, followUp([student]), 403);
  await rootReceipt.set({ teacherUid: teacher, threadId: 'unrelatedParent' });
  await commit(teacherToken, followUp([student]), 403);
  await rootReceipt.set({ teacherUid: teacher });
  const original = db.doc(announcement);
  const originalData = (await original.get()).data();
  await original.delete();
  await commit(teacherToken, followUp([student]), 403);
  await original.create(originalData);
  await commit(teacherToken, followUp([student]), 200);
  await db.doc(`users/${teacher}/announcements/FollowUp123456789012`).update({ status: 'delivered' });
  console.log('PASS: own conversation history, participant-bound teacher follow-up and denial of forged replies and audiences.');
  console.log('PASS: JPEG shape and size, teacher and audience permissions, receipt-bound immutable reply, and own-teacher ordered query.');
}

main().catch(error => { console.error(error.message); process.exitCode = 1; }).finally(() => db.terminate());
