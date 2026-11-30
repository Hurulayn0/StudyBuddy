const encoder = new TextEncoder();
const tokenUrl = "https://oauth2.googleapis.com/token";
let cachedToken;

export class GoogleError extends Error {
  constructor(service, code, status = 0) {
    super(`${service}: ${code}`);
    this.service = service;
    this.code = code;
    this.status = status;
  }
}

function code(value) {
  return typeof value === "string" && /^[A-Z_0-9]{1,70}$/.test(value) ? value : undefined;
}

export class GoogleRequests {
  used = 0;

  constructor(fetcher = (url, init) => fetch(url, init)) {
    this.fetcher = fetcher;
  }

  async post(service, url, payload, token) {
    if (this.used >= 48) throw new GoogleError(service, "SUBREQUEST_BUDGET");
    this.used++;
    const form = payload instanceof URLSearchParams;
    const headers = { "Content-Type": form ? "application/x-www-form-urlencoded" : "application/json" };
    if (token) headers.Authorization = `Bearer ${token}`;
    let response;
    try {
      response = await this.fetcher(url, {
        method: "POST", headers, body: form ? payload : JSON.stringify(payload),
        redirect: "manual", signal: AbortSignal.timeout(10_000),
      });
    } catch {
      throw new GoogleError(service, "TRANSPORT_UNKNOWN");
    }
    if (response.status >= 300 && response.status < 400) {
      throw new GoogleError(service, "UNEXPECTED_REDIRECT", response.status);
    }
    let data;
    try {
      data = await response.json();
    } catch {
      throw new GoogleError(service, "RESPONSE_UNREADABLE", response.status);
    }
    if (response.ok) return data;
    const detail = data?.error?.details?.find?.(entry => entry["@type"] === "type.googleapis.com/google.firebase.fcm.v1.FcmError");
    throw new GoogleError(service,
      code(detail?.errorCode) ?? code(data?.error?.status) ?? `HTTP_${response.status}`, response.status);
  }
}

function base64url(bytes) {
  return btoa(String.fromCharCode(...bytes)).replaceAll("+", "-").replaceAll("/", "_").replace(/=+$/, "");
}

export async function serviceToken(requests, env) {
  const account = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT ?? "{}");
  if (account.type !== "service_account" || account.project_id !== env.FIREBASE_PROJECT_ID ||
      !account.client_email || !account.private_key_id || !account.private_key?.startsWith("-----BEGIN PRIVATE KEY-----")) {
    throw new GoogleError("OAuth", "SERVICE_ACCOUNT_CONFIGURATION");
  }
  const now = Math.floor(Date.now() / 1000);
  const keyId = account.private_key_id;
  if (cachedToken?.keyId === keyId && cachedToken.until > now + 60) return cachedToken.value;
  const pem = account.private_key.replace(/-----[^-]+-----|\s/g, "");
  const key = await crypto.subtle.importKey("pkcs8", Uint8Array.from(atob(pem), c => c.charCodeAt(0)),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["sign"]);
  const jwt = [
    { alg: "RS256", typ: "JWT", kid: keyId },
    {
      iss: account.client_email, aud: tokenUrl, iat: now, exp: now + 3600,
      scope: "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/firebase.messaging https://www.googleapis.com/auth/identitytoolkit",
    },
  ].map(part => base64url(encoder.encode(JSON.stringify(part)))).join(".");
  const signature = await crypto.subtle.sign("RSASSA-PKCS1-v1_5", key, encoder.encode(jwt));
  const oauth = await requests.post("OAuth", tokenUrl, new URLSearchParams({
    grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
    assertion: `${jwt}.${base64url(new Uint8Array(signature))}`,
  }));
  if (!oauth.access_token || !Number.isFinite(oauth.expires_in)) throw new GoogleError("OAuth", "TOKEN_MISSING");
  cachedToken = { keyId, value: oauth.access_token, until: now + oauth.expires_in };
  return cachedToken.value;
}

export async function hash(value) {
  const bytes = await crypto.subtle.digest("SHA-256", encoder.encode(value));
  return Array.from(new Uint8Array(bytes), byte => byte.toString(16).padStart(2, "0")).join("");
}

export function sendPush(requests, project, accessToken, token, uid, inboxId, followUp) {
  return requests.post("FCM", `https://fcm.googleapis.com/v1/projects/${project}/messages:send`, {
    message: {
      token,
      data: { type: "teacher_announcement", recipientUid: uid, announcementId: inboxId,
        ...(followUp ? { conversation: "true" } : {}) },
      android: { priority: "HIGH", ttl: "86400s" },
    },
  }, accessToken);
}
