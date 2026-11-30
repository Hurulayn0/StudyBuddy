import { GoogleError, hash, sendPush } from "./google.mjs";
import {
  afterDoc, and, ascending, create, fieldPath, filter, lastId, patch, requireVersion,
} from "./firestore.mjs";

const LEASE_MS = 10 * 60_000; // Also understood by the desktop sender.
const DEVICE_PAGE = 4;
const ANNOUNCEMENT_PATH = /\/users\/([A-Za-z0-9_-]{1,128})\/announcements\/([A-Za-z0-9]{20})$/;
const SAFE_ID = /^[A-Za-z0-9_-]{1,128}$/;
const mask = (...paths) => ({ fields: paths.map(fieldPath => ({ fieldPath })) });

export async function drainQueue(db, { now = Date.now(), accounts, send, log = console }) {
  const queued = await db.query(db.root, "announcements", {
    group: true, where: filter("status", "EQUAL", "queued"), orderBy: [ascending("sentAt")], limit: 5,
  });
  const scheduled = await db.query(db.root, "announcements", {
    group: true,
    where: and(filter("status", "EQUAL", "scheduled"), filter("scheduledFor", "LESS_THAN_OR_EQUAL", new Date(now))),
    orderBy: [ascending("scheduledFor")], limit: 2,
  });
  const report = { completed: 0, rejected: 0, failed: 0 };
  // Give each queue a turn even when the other has a backlog.
  const jobs = [queued[0], scheduled[0], queued[1], scheduled[1], ...queued.slice(2)];
  for (let round = 0; round < 6 && db.requests.used <= 34; round++) {
    for (let index = 0; index < jobs.length && db.requests.used <= 34; index++) {
      const entry = jobs[index];
      const path = entry && ANNOUNCEMENT_PATH.exec(entry.name);
      if (!path || entry.name !== db.name(`users/${path[1]}/announcements/${path[2]}`) ||
          (entry.data.leaseUntil ?? 0) > now) continue;
      try {
        const result = await work(db, entry, path[1], path[2], accounts, send);
        jobs[index] = result.entry;
        if (result.status) report[result.status]++;
      } catch (error) {
        jobs[index] = null;
        if (error instanceof GoogleError && ["ABORTED", "FAILED_PRECONDITION", "ALREADY_EXISTS"].includes(error.code)) continue;
        report.failed++;
        log.error("Announcement queue operation failed", error.service ?? "Worker", error.code ?? "UNEXPECTED");
      }
    }
  }
  return report;
}

async function update(db, entry, data, { remove, timestamps } = {}) {
  const result = await db.commit([patch(entry.name, data, { remove, timestamps, condition: requireVersion(entry) })]);
  const written = result.writeResults[0];
  const next = { ...entry.data, ...data };
  remove?.forEach(key => delete next[key]);
  timestamps?.forEach((key, index) => { next[key] = written.transformResults[index].timestampValue; });
  return { ...entry, version: written.updateTime, data: next };
}

async function work(db, candidate, teacherUid, id, accounts, send) {
  const teacher = db.name(`users/${teacherUid}`);
  const inboxId = `${teacherUid}_${id}`;
  const lease = Date.now() + LEASE_MS;
  const promote = candidate.data.status === "scheduled";
  const entry = await update(db, candidate, {
    leaseUntil: lease, ...(promote ? { status: "queued" } : {}),
  }, promote ? { timestamps: ["sentAt"] } : undefined);
  const data = entry.data;
  const { linkKind, linkId } = data;
  if (typeof data.title !== "string" || !data.title || data.title.length > 240 ||
      typeof data.body !== "string" || !data.body || data.body.length > 4000 ||
      !["general", "assignment", "exam"].includes(data.type ?? "general") ||
      ((linkKind != null || linkId != null) && (!["lesson", "coursework"].includes(linkKind) || !SAFE_ID.test(linkId ?? "")))) {
    return reject(db, entry, "INVALID_ANNOUNCEMENT");
  }

  if (data.imageJpeg != null && (typeof data.imageJpeg !== "string" || data.imageJpeg.length > 49152 ||
      !new RegExp("^/9j/([A-Za-z0-9+/]{4})*([A-Za-z0-9+/]{2}==|[A-Za-z0-9+/]{3}=)?$").test(data.imageJpeg))) {
    return reject(db, entry, "INVALID_IMAGE");
  }
  let ids = data.recipientIds ?? data.targets;
  if (ids == null) {
    const roster = await db.query(teacher, "students", { select: mask("lessonAssignment"), limit: 1001 });
    if (roster.length > 1000) return reject(db, entry, "LEGACY_ROSTER_TOO_LARGE", true);
    ids = roster.filter(doc => !doc.data.lessonAssignment).map(doc => lastId(doc.name));
  }
  if (!Array.isArray(ids) || !ids.length || ids.length > 200 ||
      ids.some(uid => typeof uid !== "string" || !SAFE_ID.test(uid))) {
    return reject(db, entry, "INVALID_OR_EMPTY_RECIPIENTS", data.targets == null);
  }
  ids = [...new Set(ids)];
  const progress = data.cloudProgress?.generation === data.sentAt ? data.cloudProgress : {
    generation: data.sentAt, offset: 0, cursor: "", received: 0, covered: 0,
    accepted: 0, unconfirmed: 0, firstPush: "", recipientAccepted: false,
    retryable: false, errors: {},
  };
  const uid = ids[progress.offset];
  const result = await deliverPage(db, entry, teacher, uid, inboxId, progress.cursor, accounts, send);
  if (result.rejectTeacher) return reject(db, entry, "TEACHER_NOT_AUTHORIZED", true);

  const errors = { ...progress.errors };
  if (!result.allowed) errors.RECIPIENT_NOT_AUTHORIZED = (errors.RECIPIENT_NOT_AUTHORIZED ?? 0) + 1;
  for (const outcome of result.outcomes) {
    if (outcome.status === "accepted") {
      if (outcome.count) progress.accepted++;
      progress.recipientAccepted = true;
      if (outcome.sentAt && (!progress.firstPush || Date.parse(outcome.sentAt) < Date.parse(progress.firstPush))) {
        progress.firstPush = outcome.sentAt;
      }
    } else {
      const code = outcome.errorCode ?? "PUSH_UNCONFIRMED";
      if (outcome.count) {
        errors[code] = (errors[code] ?? 0) + 1;
        progress.unconfirmed++;
      }
      if (outcome.status === "invalidToken") progress.retryable = true;
    }
  }
  if (!result.nextPage) {
    progress.offset++;
    if (result.received) progress.received++;
    if (progress.recipientAccepted) progress.covered++;
    progress.recipientAccepted = false;
  }
  progress.cursor = result.nextPage ?? "";
  progress.errors = errors;

  const done = progress.offset === ids.length;
  const fields = done ? {
    status: "delivered", intendedRecipientCount: ids.length, recipientCount: progress.received,
    pushAccepted: progress.accepted, pushUnconfirmed: progress.unconfirmed, recipientsWithPush: progress.covered,
    retryable: progress.retryable, pushErrors: errors,
    pushSentAt: progress.firstPush ? new Date(progress.firstPush) : null,
  } : { cloudProgress: progress };
  fields.recipientIds = ids;
  const remove = done ? ["cloudProgress", "leaseUntil", "deliveryError"] : ["leaseUntil"];
  const timestamps = done ? ["completedAt"] : undefined;
  const commit = await db.commit([
    patch(entry.name, fields, { remove, timestamps, condition: requireVersion(entry) }), ...result.writes,
  ]);
  if (result.invalidDevices.length) {
    // A refreshed registration must survive a rejection for its previous token.
    try {
      await db.batchWrite(result.invalidDevices.map(device => ({ delete: device.name, currentDocument: requireVersion(device) })));
    } catch (error) {
      console.error("Invalid registration cleanup failed", error.code ?? "UNEXPECTED");
    }
  }
  if (done) return { status: "completed" };
  return {
    entry: { name: entry.name, version: commit.writeResults[0].updateTime, data: { ...data, ...fields, leaseUntil: 0 } },
  };
}

async function reject(db, entry, deliveryError, retryable = false) {
  await update(db, entry, { status: "rejected", deliveryError, retryable }, {
    remove: ["cloudProgress", "leaseUntil"], timestamps: ["completedAt"],
  });
  return { status: "rejected" };
}

function recorded(attempt) {
  return attempt?.data.status === "claimed"
    ? { status: "unknown", errorCode: "RESULT_NOT_RECORDED" }
    : attempt?.data;
}

async function deliverPage(db, entry, teacher, uid, inboxId, cursor, accounts, send) {
  const student = db.name(`users/${uid}`);
  const directory = db.name("directories/students");
  const assignment = teacher + "/students/" + uid;
  const inbox = student + "/inbox/" + inboxId;
  const discovery = student + "/teachers/" + lastId(teacher);
  const { linkKind, linkId, threadId, replyTo } = entry.data;
  const followUp = threadId != null || replyTo != null;
  const linked = linkKind && teacher + `/${linkKind === "lesson" ? "lessons" : "coursework"}/${linkId}`;
  const { documents, transaction } = await db.read([
    teacher, student, assignment, inbox, directory, discovery, ...(linked ? [linked] : []),
  ], {
    start: true, mask: ["role", "students", "lessonId", "standalone", "displayName", "name", fieldPath("members", uid)],
  });
  let committed = false;
  try {
    const teacherProfile = documents.get(teacher)?.data;
    if (teacherProfile?.role !== "teacher") return { rejectTeacher: true };
    const directoryProfile = documents.get(directory);
    const members = directoryProfile ? directoryProfile.data.members ?? {} :
      (await db.read([teacher], { mask: ["studentDirectory"], transaction })).documents.get(teacher)?.data.studentDirectory;
    // Legacy deployments without a directory still require a teacher assignment and a student profile.
    let allowed = documents.get(student)?.data.role === "student" && documents.has(assignment) &&
      (!members || Object.hasOwn(members, uid));
    let teacherName;
    if (allowed) {
      const teacherUid = lastId(teacher);
      const enabled = (await accounts([teacherUid, uid])).filter(account => !account.disabled);
      const teacherAccount = enabled.find(account => account.localId === teacherUid);
      if (!teacherAccount) return { rejectTeacher: true };
      teacherName = teacherAccount.displayName || teacherProfile.displayName || teacherProfile.name || "Teacher";
      allowed = enabled.some(account => account.localId === uid);
    }
    if (allowed && followUp) {
      const valid = typeof threadId === "string" && SAFE_ID.test(threadId) &&
        typeof replyTo === "string" && /^[A-Za-z0-9_-]{1,128}~[A-Za-z0-9_-]{1,128}~[a-f0-9-]{36}$/.test(replyTo) &&
        entry.data.targets?.length === 1 && entry.data.targets[0] === uid &&
        entry.data.type === "general" && entry.data.body.length <= 500 && !linked && !entry.data.imageJpeg;
      allowed = false;
      if (valid) {
        const replyName = teacher + "/announcementReplies/" + replyTo;
        const originName = student + "/inbox/" + lastId(teacher) + "_" + threadId;
        const originalName = teacher + "/announcements/" + threadId;
        const refs = (await db.read([replyName, originName, originalName], {
          transaction, mask: ["announcementId", "studentUid", "teacherUid", "threadId"],
        })).documents;
        const reply = refs.get(replyName)?.data;
        const origin = refs.get(originName)?.data;
        allowed = refs.has(originalName) && reply?.studentUid === uid && reply.announcementId === threadId &&
          origin?.teacherUid === lastId(teacher) && origin.threadId == null;
      }
    }
    if (allowed && linked) {
      const reference = documents.get(linked)?.data;
      allowed = Array.isArray(reference?.students) && reference.students.includes(uid);
      if (allowed && linkKind === "coursework") {
        const lessonId = reference.lessonId;
        if (reference.standalone === true && lessonId == null) {
          // Recipient and teacher enrollment were already checked above.
        } else if (typeof lessonId !== "string" || !SAFE_ID.test(lessonId)) {
          allowed = false;
        } else {
          const lesson = teacher + "/lessons/" + lessonId;
          const result = await db.read([lesson], { mask: ["students"], transaction });
          allowed = result.documents.get(lesson)?.data.students?.includes(uid) === true;
        }
      }
    }
    const result = { allowed, received: documents.has(inbox), outcomes: [], writes: [], invalidDevices: [] };
    if (!allowed) return result;
    if (!documents.has(discovery)) result.writes.push(create(discovery, {}));

    const devices = await db.query(student, "devices", {
      select: mask("token"), orderBy: [ascending("__name__")],
      ...(cursor ? { startAt: afterDoc(cursor) } : {}), limit: DEVICE_PAGE + 1,
    }, transaction);
    const page = devices.slice(0, DEVICE_PAGE);
    if (devices.length > DEVICE_PAGE) result.nextPage = page.at(-1).name;
    const attemptRoot = entry.name + "/pushAttempts/";
    const registrations = await Promise.all(page.map(async device => {
      const token = device.data.token;
      if (typeof token !== "string" || !token || token.length > 4096) return { device };
      const [deviceHash, tokenHash] = await Promise.all([hash(JSON.stringify([uid, lastId(device.name)])), hash(JSON.stringify([uid, token]))]);
      return { device, token, deviceKey: attemptRoot + deviceHash, tokenKey: attemptRoot + "token-" + tokenHash, tokenHash };
    }));
    const attemptNames = [...new Set(registrations.flatMap(r => r.deviceKey ? [r.deviceKey, r.tokenKey] : []))];
    const previous = attemptNames.length
      ? (await db.read(attemptNames, { transaction })).documents : new Map();
    const claims = [];
    if (!result.received) {
      claims.push(create(inbox, {
        title: entry.data.title, body: entry.data.body, type: entry.data.type ?? "general",
        teacherUid: lastId(teacher), sentAt: new Date(entry.data.sentAt),
        teacherName: String(teacherName).slice(0, 120),
        ...(followUp ? { threadId } : {}),
        ...(linked ? { linkKind, linkId } : {}),
        ...(typeof entry.data.imageJpeg === "string" && entry.data.imageJpeg.length > 0 && entry.data.imageJpeg.length <= 49152
          ? { imageJpeg: entry.data.imageJpeg } : {}),
      }));
      result.received = true;
    }
    const pending = new Map();
    for (const registration of registrations) {
      const { deviceKey, tokenKey, token, tokenHash } = registration;
      if (!deviceKey) continue;
      const deviceAttempt = previous.get(deviceKey);
      if (deviceAttempt && (deviceAttempt.data.status !== "invalidToken" || deviceAttempt.data.tokenHash === tokenHash)) continue;
      claims.push(deviceAttempt
        ? patch(deviceKey, { status: "claimed", tokenHash }, { condition: requireVersion(deviceAttempt) })
        : create(deviceKey, { status: "claimed", tokenHash }));
      if (previous.has(tokenKey) || pending.has(tokenKey)) continue;
      claims.push(create(tokenKey, { status: "claimed" }));
      pending.set(tokenKey, token);
    }
    if (claims.length) {
      // The write fence makes a lost lease or desktop takeover fail before any network send.
      const fence = patch(entry.name, { leaseUntil: entry.data.leaseUntil }, { condition: requireVersion(entry) });
      const commit = await db.commit([fence, ...claims], transaction);
      entry.version = commit.writeResults[0].updateTime;
      committed = true;
    }
    const sends = new Map(await Promise.all([...pending].map(async ([key, token]) =>
      [key, await attemptPush(send, token, uid, inboxId, followUp)])));
    const counted = new Set();
    for (const { device, deviceKey, tokenKey, tokenHash } of registrations) {
      const deviceAttempt = previous.get(deviceKey);
      const tokenAttempt = previous.get(tokenKey);
      const useDeviceAttempt = deviceAttempt &&
        (deviceAttempt.data.status !== "invalidToken" || deviceAttempt.data.tokenHash === tokenHash);
      const outcome = !deviceKey ? { status: "failed", errorCode: "INVALID_DEVICE_RECORD" }
        : useDeviceAttempt ? recorded(deviceAttempt)
        : sends.get(tokenKey) ?? recorded(tokenAttempt);
      if (deviceKey && (!useDeviceAttempt || deviceAttempt.data.status === "claimed")) {
        result.writes.push(patch(deviceKey, { ...storeOutcome(outcome), tokenHash }));
      }
      if (outcome.status === "invalidToken") result.invalidDevices.push(device);
      const trackedToken = sends.has(tokenKey) || tokenAttempt;
      const count = !trackedToken ||
        (!counted.has(tokenKey) && tokenAttempt?.data.countedGeneration !== entry.data.sentAt);
      if (trackedToken && count) {
        counted.add(tokenKey);
        result.writes.push(patch(tokenKey, {
          ...storeOutcome(sends.get(tokenKey) ?? recorded(tokenAttempt)),
          countedGeneration: entry.data.sentAt,
        }));
      }
      result.outcomes.push({ ...outcome, count });
    }
    return result;
  } finally {
    if (!committed && transaction) {
      try { await db.rollback(transaction); }
      catch (error) { console.error("Firestore rollback failed", error.code ?? "UNEXPECTED"); }
    }
  }
}

function storeOutcome(outcome) {
  return {
    status: outcome.status,
    ...(outcome.sentAt ? { sentAt: new Date(outcome.sentAt) } : {}),
    ...(outcome.messageId ? { messageId: outcome.messageId } : {}),
    ...(outcome.errorCode ? { errorCode: outcome.errorCode } : {}),
  };
}

async function attemptPush(send, token, uid, inboxId, followUp) {
  try {
    const { name } = await (followUp ? send(token, uid, inboxId, true) : send(token, uid, inboxId));
    if (typeof name !== "string" || !name.includes("/messages/")) {
      return { status: "unknown", errorCode: "FCM_MESSAGE_ID_MISSING" };
    }
    return { status: "accepted", messageId: name, sentAt: new Date().toISOString() };
  } catch (error) {
    if (!(error instanceof GoogleError)) return { status: "unknown", errorCode: "RESULT_NOT_RECORDED" };
    if (error.code === "UNREGISTERED") return { status: "invalidToken", errorCode: error.code };
    const ambiguous = !error.status || error.status >= 500 || error.code === "RESPONSE_UNREADABLE";
    return { status: ambiguous ? "unknown" : "failed", errorCode: error.code };
  }
}

export const fcmSender = (requests, project, accessToken) =>
  (token, uid, id, followUp) => sendPush(requests, project, accessToken, token, uid, id, followUp);

// Process only the authenticated teacher's selected queued notice. Cron shares these leases and push claims.
export async function deliverAnnouncement(db, teacherUid, id, { accounts, send }) {
  const name = db.name(`users/${teacherUid}/announcements/${id}`);
  let entry = (await db.read([name])).documents.get(name);
  if (!entry) return "missing";
  for (let round = 0; round < 6 && db.requests.used <= 32; round++) {
    if (entry.data.status !== "queued") return entry.data.status;
    if ((entry.data.leaseUntil ?? 0) > Date.now()) return "pending";
    try {
      const result = await work(db, entry, teacherUid, id, accounts, send);
      if (result.status) return result.status;
      entry = result.entry;
    } catch (error) {
      if (error instanceof GoogleError && ["ABORTED", "FAILED_PRECONDITION", "ALREADY_EXISTS"].includes(error.code)) return "pending";
      throw error;
    }
  }
  return "pending";
}
