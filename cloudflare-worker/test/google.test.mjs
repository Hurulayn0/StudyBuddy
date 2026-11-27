import assert from "node:assert/strict";
import { test } from "node:test";
import { GoogleError, GoogleRequests, sendPush, serviceToken } from "../src/google.mjs";

test("OAuth signs a short-lived, project-bound service-account assertion", async () => {
  const pair = await crypto.subtle.generateKey({
    name: "RSASSA-PKCS1-v1_5", hash: "SHA-256", modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]),
  }, true, ["sign", "verify"]);
  const pem = Buffer.from(await crypto.subtle.exportKey("pkcs8", pair.privateKey)).toString("base64");
  const account = {
    type: "service_account", project_id: "test-project", private_key_id: "test-key",
    client_email: "sender@example.test", private_key: `-----BEGIN PRIVATE KEY-----\n${pem}\n-----END PRIVATE KEY-----`,
  };
  const requests = new GoogleRequests(async (url, init) => {
    assert.equal(url, "https://oauth2.googleapis.com/token");
    assert.equal(init.redirect, "manual");
    const [header, payload, signature] = init.body.get("assertion").split(".");
    assert.equal(JSON.parse(Buffer.from(header, "base64url")).alg, "RS256");
    const claim = JSON.parse(Buffer.from(payload, "base64url"));
    assert.equal(claim.aud, url);
    assert.equal(claim.iss, account.client_email);
    assert.equal(claim.exp - claim.iat, 3600);
    assert.match(claim.scope, /firebase\.messaging/);
    assert.equal(await crypto.subtle.verify("RSASSA-PKCS1-v1_5", pair.publicKey,
      Buffer.from(signature, "base64url"), Buffer.from(header + "." + payload)), true);
    return Response.json({ access_token: "fake-oauth-token", expires_in: 3600 });
  });
  const env = { FIREBASE_PROJECT_ID: account.project_id, FIREBASE_SERVICE_ACCOUNT: JSON.stringify(account) };
  assert.equal(await serviceToken(requests, env), "fake-oauth-token");
  assert.equal(await serviceToken(requests, env), "fake-oauth-token");
  assert.equal(requests.used, 1);
  await assert.rejects(serviceToken(requests, { ...env, FIREBASE_PROJECT_ID: "different" }), /SERVICE_ACCOUNT_CONFIGURATION/);
});

test("FCM uses a data-only payload and records a sanitized FCM error code", async () => {
  const requests = new GoogleRequests(async (url, init) => {
    assert.equal(url, "https://fcm.googleapis.com/v1/projects/test-project/messages:send");
    assert.equal(init.headers.Authorization, "Bearer fake-access-token");
    const { message } = JSON.parse(init.body);
    assert.deepEqual(message, {
      token: "fake-registration", android: { priority: "HIGH", ttl: "86400s" },
      data: { type: "teacher_announcement", recipientUid: "student", announcementId: "teacher_announcement" },
    });
    return Response.json({ error: { message: "private details", status: "NOT_FOUND",
      details: [{ "@type": "type.googleapis.com/google.firebase.fcm.v1.FcmError", errorCode: "UNREGISTERED" }] } }, { status: 404 });
  });
  await assert.rejects(sendPush(requests, "test-project", "fake-access-token", "fake-registration", "student", "teacher_announcement"),
    error => error instanceof GoogleError && error.code === "UNREGISTERED" && !error.message.includes("private"));
});

test("fetch budget reserves room beneath Workers Free's hard limit", async () => {
  const requests = new GoogleRequests(() => Response.json({}));
  for (let offset = 0; offset < 48; offset++) await requests.post("test", "https://example.test", {});
  await assert.rejects(requests.post("test", "https://example.test", {}), /SUBREQUEST_BUDGET/);
  assert.equal(requests.used, 48);
});

test("Google requests reject redirect responses without following them", async () => {
  const requests = new GoogleRequests((url, init) => {
    assert.equal(url, "https://firestore.googleapis.com/test");
    assert.equal(init.redirect, "manual");
    return Response.redirect("https://example.test/redirected", 307);
  });
  await assert.rejects(requests.post("Firestore", "https://firestore.googleapis.com/test", {}, "test-token"),
    error => error instanceof GoogleError && error.code === "UNEXPECTED_REDIRECT" && error.status === 307);
  assert.equal(requests.used, 1);
});
