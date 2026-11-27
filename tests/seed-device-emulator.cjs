// Local test fixtures only. No production credentials or services are used.
const assert = require('node:assert/strict');
const { createRequire } = require('node:module');
const req = createRequire(require('node:path').resolve('functions/package.json'));
assert.match(process.env.FIRESTORE_EMULATOR_HOST ?? '', /^127\.0\.0\.1:[0-9]+$/);
assert.match(process.env.FIREBASE_AUTH_EMULATOR_HOST ?? '', /^127\.0\.0\.1:[0-9]+$/);
const { initializeApp } = req('firebase-admin/app');
const { getAuth } = req('firebase-admin/auth');
const { getFirestore, Timestamp } = req('firebase-admin/firestore');
initializeApp({ projectId: 'demo-studybuddy' });
async function main() {
  const db = getFirestore();
  for (const [uid, role, email, displayName] of [
    ['device_teacher', 'teacher', 'teacher-device@example.test', 'Local teacher'],
    ['device_student', 'student', 'student-device@example.test', 'Local student'],
    ['device_second_student', 'student', 'second-device@example.test', 'Second student'],
  ]) {
    const fields = { email, displayName, password: 'DeviceTest123!' };
    try { await getAuth().createUser({ uid, ...fields }); }
    catch (error) { if (error.code !== 'auth/uid-already-exists') throw error; await getAuth().updateUser(uid, fields); }
    await db.doc(`users/${uid}`).set({ role });
  }
  await db.doc('users/device_teacher/students/device_student').set({});
  await db.doc('users/device_student/teachers/device_teacher').set({});
  await db.doc('users/device_teacher/students/device_second_student').delete();
  await db.doc('users/device_second_student/teachers/device_teacher').delete();
  const { syncStudentDirectory } = require('../functions/student-directory');
  await syncStudentDirectory(db, getAuth());
  await db.doc('users/device_teacher/lessons/device_course').set({ name: 'Device verification course', teacher: 'Local teacher', room: 'B101', start: Date.now() + 3600000, end: Date.now() + 7200000, students: [] });
  for (const type of ['assignment', 'exam']) {
    await db.doc(`users/device_teacher/coursework/device_${type}`).set({ lessonId: 'device_course', title: `Device ${type}`, body: 'Local verification details', type, due: Timestamp.fromMillis(Date.now() + 86400000), students: ['device_student'] });
  }
  for (const [id, linkKind, linkId] of [['course', 'lesson', 'device_course'], ['assignment', 'coursework', 'device_assignment'], ['exam', 'coursework', 'device_exam'], ['deleted', 'lesson', 'deleted_course'], ['malformed', 'lesson', 'bad/id'], ['general', null, null]]) {
    await db.doc(`users/device_student/inbox/device_${id}`).set({ title: `Verification ${id}`, body: 'Local announcement details', type: id === 'exam' ? 'exam' : id === 'assignment' ? 'assignment' : 'general', sentAt: Timestamp.now(), teacherUid: 'device_teacher', ...(linkKind ? { linkKind, linkId } : {}) });
  }
  if (process.argv[2]) {
    const imageJpeg = require('node:fs').readFileSync(process.argv[2]).toString('base64');
    assert.ok(imageJpeg.length > 0 && imageJpeg.length <= 49152);
    await db.doc('users/device_teacher/lessons/device_push_course').set({
      name: 'Notification integration course', teacher: 'Local teacher', room: 'B102',
      start: Date.now() + 10800000, end: Date.now() + 14400000, students: ['device_student'],
    });
    for (const [id, type, image] of [
      ['academicPictureAssignment', 'assignment', imageJpeg],
      ['academicInvalidImageExam', 'exam', 'not a valid JPEG'],
    ]) {
      const title = `Academic ${type} notification`;
      await db.doc(`users/device_teacher/coursework/${id}`).set({
        lessonId: 'device_push_course', title: `Academic ${type} detail`, body: 'Local coursework detail',
        type, due: Timestamp.fromMillis(Date.now() + 86400000), students: ['device_student'],
      });
      const item = {
        title, body: 'Local academic notification', type, sentAt: Timestamp.now(), imageJpeg: image,
        linkKind: 'coursework', linkId: id,
      };
      await db.doc(`users/device_teacher/announcements/${id}`).set({
        ...item, createdAt: Timestamp.now(), status: 'delivered', recipientCount: 1, pushAccepted: 1, recipientsWithPush: 1,
      });
      await db.doc(`users/device_student/inbox/device_teacher_${id}`).set({ ...item, teacherUid: 'device_teacher' });
    }
  }
  console.log('Local Android fixtures ready: device_teacher, device_student (demo-studybuddy only)');
}
main().catch(error => { console.error(error); process.exitCode = 1; });
