// Local test fixtures only. No production credentials or services are used.
const assert = require('node:assert/strict');
const { createRequire } = require('node:module');
const req = createRequire(require('node:path').resolve('functions/package.json'));
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080');
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099');
const { initializeApp } = req('firebase-admin/app');
const { getAuth } = req('firebase-admin/auth');
const { getFirestore, Timestamp } = req('firebase-admin/firestore');
initializeApp({ projectId: 'demo-studybuddy' });
async function main() {
  const db = getFirestore();
  for (const role of ['teacher', 'student']) {
    const uid = `device_${role}`;
    const fields = { email: `${role}-device@example.test`, password: 'DeviceTest123!' };
    try { await getAuth().createUser({ uid, ...fields }); }
    catch (error) { if (error.code !== 'auth/uid-already-exists') throw error; await getAuth().updateUser(uid, fields); }
    await db.doc(`users/${uid}`).set(role === 'teacher' ? { role, studentDirectory: {
      device_student: { name: 'Local student', email: 'student-device@example.test' },
      device_second_student: { name: 'Second student', email: 'second-device@example.test' },
    } } : { role });
  }
  await db.doc('users/device_teacher/students/device_student').set({});
  await db.doc('users/device_student/teachers/device_teacher').set({});
  await db.doc('users/device_second_student').set({ role: 'student' });
  await db.doc('users/device_teacher/students/device_second_student').set({});
  await db.doc('users/device_second_student/teachers/device_teacher').set({});
  await db.doc('users/device_teacher/lessons/device_course').set({ name: 'Device verification course', teacher: 'Local teacher', room: 'B101', start: Date.now() + 3600000, end: Date.now() + 7200000, students: [] });
  for (const type of ['assignment', 'exam']) {
    await db.doc(`users/device_teacher/coursework/device_${type}`).set({ lessonId: 'device_course', title: `Device ${type}`, body: 'Local verification details', type, due: Timestamp.fromMillis(Date.now() + 86400000), students: ['device_student'] });
  }
  for (const [id, linkKind, linkId] of [['course', 'lesson', 'device_course'], ['assignment', 'coursework', 'device_assignment'], ['exam', 'coursework', 'device_exam'], ['deleted', 'lesson', 'deleted_course'], ['malformed', 'lesson', 'bad/id'], ['general', null, null]]) {
    await db.doc(`users/device_student/inbox/device_${id}`).set({ title: `Verification ${id}`, body: 'Local announcement details', type: id === 'exam' ? 'exam' : id === 'assignment' ? 'assignment' : 'general', sentAt: Timestamp.now(), teacherUid: 'device_teacher', ...(linkKind ? { linkKind, linkId } : {}) });
  }
  console.log('Local Android fixtures ready: device_teacher, device_student (demo-studybuddy only)');
}
main().catch(error => { console.error(error); process.exitCode = 1; });