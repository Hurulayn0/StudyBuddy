import { verifyIdToken } from "./id-token.mjs";
import { directoryAccounts } from "./directory.mjs";
import { deliverAnnouncement, fcmSender } from "./delivery.mjs";
import { Firestore } from "./firestore.mjs";
import { GoogleRequests, serviceToken } from "./google.mjs";
const respond = (status, state) => Response.json({ state }, { status, headers: { "Cache-Control": "no-store" } });

export async function instantDelivery(request, env, verify = verifyIdToken) {
  const path = new URL(request.url).pathname.match(/^\/v1\/announcements\/([A-Za-z0-9]{20})\/deliver$/);
  if (!path) return respond(404, "not_found");
  if (request.method !== "POST") return respond(405, "method_not_allowed");
  if (env.FIREBASE_PROJECT_ID !== "studybuddy-78253") return respond(503, "unavailable");
  const bearer = request.headers.get("Authorization")?.match(/^Bearer ([A-Za-z0-9_.-]{1,8192})$/)?.[1];
  let claim;
  try { claim = await verify(bearer, env.FIREBASE_PROJECT_ID); }
  catch { return respond(401, "unauthorized"); }
  try {
    const requests = new GoogleRequests(), project = env.FIREBASE_PROJECT_ID;
    const token = await serviceToken(requests, env);
    const db = new Firestore(requests, project, token);
    const accounts = directoryAccounts(requests, project, token);
    const profile = db.name(`users/${claim.sub}`);
    const teacher = (await db.read([profile], { mask: ["role"] })).documents.get(profile);
    if (teacher?.data.role !== "teacher") return respond(403, "forbidden");
    const account = (await accounts([claim.sub])).find(user => user.localId === claim.sub);
    if (!account || account.disabled || Number(account.validSince ?? 0) > claim.auth_time) return respond(403, "forbidden");
    const state = await deliverAnnouncement(db, claim.sub, path[1], { accounts, send: fcmSender(requests, project, token) });
    if (state === "missing") return respond(404, "not_found");
    return respond(["completed", "delivered", "rejected", "draft", "scheduled"].includes(state) ? 200 : 202, state);
  } catch (error) {
    console.error("Instant delivery failed", error.service ?? "Worker", error.code ?? "UNEXPECTED");
    return respond(503, "queued_for_retry");
  }
}
