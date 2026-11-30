// Free Spark-compatible sender: run on a trusted computer, never inside the APK.
const path = require("node:path");
const project = process.env.GCLOUD_PROJECT || "studybuddy-78253";
if (project !== "studybuddy-78253" && project !== "demo-studybuddy") throw new Error("Unexpected project");
process.env.GCLOUD_PROJECT = project;
const { deliverAnnouncement, db } = require("./delivery");
const { getApp, initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { syncStudentDirectory } = require("./student-directory");
const { getMessaging } = require("firebase-admin/messaging");
const { FieldValue, Timestamp } = require("firebase-admin/firestore");

async function configure() {
  if (process.env.FIRESTORE_EMULATOR_HOST) {
    if (project !== "demo-studybuddy") throw new Error("Emulators require demo-studybuddy");
    process.env.FUNCTIONS_EMULATOR = "true";
    return getApp();
  }
  if (project === "demo-studybuddy" || process.env.FIREBASE_AUTH_EMULATOR_HOST) {
    throw new Error("Use the demo project with the local Firebase emulators.");
  }
  // Optional desktop mode: reuse the user's existing CLI login only in memory.
  if (process.env.FIREBASE_CLI_ROOT) {
    const root = process.env.FIREBASE_CLI_ROOT;
    const auth = require(path.join(root, "lib/auth"));
    const api = require(path.join(root, "lib/api"));
    const account = auth.getGlobalDefaultAccount();
    if (!account?.tokens?.refresh_token) throw new Error("Run firebase login first");
    // Let Firestore's installed Google Auth version construct its own refresh client.
    db.settings({ credentials: {
      type: "authorized_user",
      client_id: api.clientId(),
      client_secret: api.clientSecret(),
      refresh_token: account.tokens.refresh_token,
    } });
    // Admin Messaging accepts a refreshing access-token credential. Firestore above
    // uses Google Auth's authorized-user credentials independently.
    const app = initializeApp({ projectId: project, credential: {
      getAccessToken: async () => {
        const token = await auth.getAccessToken(account.tokens.refresh_token, [
          "https://www.googleapis.com/auth/cloud-platform", "https://www.googleapis.com/auth/firebase",
        ]);
        return { access_token: token.access_token, expires_in: Math.max(60, Math.floor((token.expires_at-Date.now())/1000)) };
      },
    }}, "local-sender");
    // Keep the core free of desktop login dependencies.
    require("./delivery").setMessaging(getMessaging(app));
    require("./delivery").setAccounts(getAuth(app));
    return app;
  }
  // Otherwise use ADC (GOOGLE_APPLICATION_CREDENTIALS / gcloud ADC).
  return getApp();
}

async function drainTeacher(teacher) {
  const announcements = teacher.ref.collection("announcements");
  const now = Timestamp.now();
  const due = await announcements.where("status", "==", "scheduled")
    .where("scheduledFor", "<=", now).limit(10).get().catch(error => {
      console.error(`Scheduled queue unavailable (${error.code || "unknown"}). Immediate queue will still run.`);
      return null;
    });
  for (const entry of due?.docs ?? []) {
    await db.runTransaction(async (tx) => {
      const current = await tx.get(entry.ref);
      if (current.get("status") === "scheduled" && current.get("scheduledFor").toMillis() <= now.toMillis()) {
        tx.update(entry.ref, { status: "queued", sentAt: FieldValue.serverTimestamp() });
      }
    });
  }
  const queue = await announcements.where("status", "==", "queued").limit(10).get();
  let count = 0;
  for (const after of queue.docs) {
    if ((after.get("leaseUntil") || 0) > Date.now()) continue;
    try {
      await deliverAnnouncement({ data: { before: { get: () => "draft" }, after },
        params: { teacherUid: teacher.id, announcementId: after.id } });
      count++;
    } catch (error) {
      console.error(`Announcement processing failed (${error.code || "unknown"}); queued work retained.`);
    }
  }
  return count;
}
async function main() {
  const app = await configure();
  if (process.argv.includes("--check")) {
    try {
      await db.collection("users").where("role", "==", "teacher").limit(1).get();
      console.log(`READY: ${project}; Firestore RunQuery on users succeeded`);
    } catch (error) {
      throw new Error(`Firestore RunQuery on projects/${project}/databases/(default)/documents/users failed (${error.code || "unknown"}).`);
    } finally {
      await db.terminate();
    }
    return;
  }
  if (process.argv.includes("--sync-directory")) {
    if (process.env.FIRESTORE_EMULATOR_HOST && !process.env.FIREBASE_AUTH_EMULATOR_HOST) {
      throw new Error("Student directory sync requires the Auth Emulator.");
    }
    try {
      console.log(`Student directory synced (${await syncStudentDirectory(db, getAuth(app))} students).`);
    } finally {
      await db.terminate();
    }
    return;
  }
  const seconds = Number(process.env.SENDER_INTERVAL_SECONDS || 60);
  if (!Number.isFinite(seconds) || seconds < 15) throw new Error("Interval must be at least 15 seconds");
  let stopped = false;
  process.on("SIGINT", () => { stopped = true; });
  process.on("SIGTERM", () => { stopped = true; });
  let teachers = [], refreshed = 0, lastDirectorySync = 0;
  const directorySyncEnabled = !process.env.FIRESTORE_EMULATOR_HOST || process.env.FIREBASE_AUTH_EMULATOR_HOST;
  console.log(`Sender running: ${project}; interval ${seconds}s. Keep this computer online.`);
  do {
    if (directorySyncEnabled && Date.now() - lastDirectorySync >= 300_000) {
      lastDirectorySync = Date.now();
      try {
        console.log(`Student directory synced (${await syncStudentDirectory(db, getAuth(app))} students).`);
      } catch (error) {
        console.error(`Student directory sync failed (${error.code || "unknown"}); delivery will continue.`);
      }
    }
    try {
      if (Date.now() - refreshed > 300000) {
        teachers = process.env.SENDER_TEACHER_UID
          ? [await db.collection("users").doc(process.env.SENDER_TEACHER_UID).get()]
          : (await db.collection("users").where("role", "==", "teacher").get()).docs;
        refreshed = Date.now();
      }
      let delivered = 0;
      for (const teacher of teachers) {
        if (stopped) break;
        try { delivered += await drainTeacher(teacher); }
        catch (error) { console.error(`Delivery failed (${error.code || "unknown"}); queued work retained.`); }
      }
      if (delivered) console.log(`Processed ${delivered} queued announcement(s).`);
    } catch (error) { console.error(`Connection failed (${error.code || "unknown"}); retrying.`); }
    if (process.argv.includes("--once")) break;
    for (let i = 0; i < seconds && !stopped; i++) await new Promise(resolve => setTimeout(resolve, 1000));
  } while (!stopped);
  await db.terminate();
}
if (require.main === module) main().catch(error => { console.error(error.message); process.exitCode = 1; });
module.exports = { drainTeacher };
