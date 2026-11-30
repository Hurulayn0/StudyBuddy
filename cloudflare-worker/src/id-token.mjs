const issuer = "https://securetoken.google.com/";
const jwksUrl = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
let cached;
const bytes = value => Uint8Array.from(atob(value.replace(/-/g, "+").replace(/_/g, "/")), c => c.charCodeAt(0));
const decode = value => JSON.parse(new TextDecoder().decode(bytes(value)));

export async function verifyIdToken(token, project, { fetcher = fetch, now = Date.now() / 1000 } = {}) {
  if (typeof token !== "string" || token.length > 8192) throw new Error("Invalid token");
  const parts = token.split(".");
  if (parts.length !== 3 || parts.some(p => !/^[A-Za-z0-9_-]+$/.test(p))) throw new Error("Invalid token");
  const header = decode(parts[0]), claim = decode(parts[1]);
  if (header.alg !== "RS256" || typeof header.kid !== "string" || !header.kid ||
      claim.aud !== project || claim.iss !== issuer + project ||
      typeof claim.sub !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(claim.sub) ||
      !Number.isFinite(claim.exp) || claim.exp <= now ||
      !Number.isFinite(claim.iat) || claim.iat > now ||
      !Number.isFinite(claim.auth_time) || claim.auth_time > now) throw new Error("Invalid token");
  if (!cached || cached.until <= now || cached.fetcher !== fetcher) {
    const response = await fetcher(jwksUrl, { redirect: "manual", signal: AbortSignal.timeout(10000) });
    if (!response.ok) throw new Error("Signing keys unavailable");
    const jwks = await response.json();
    if (!Array.isArray(jwks.keys)) throw new Error("Invalid signing keys");
    cached = { keys: jwks.keys, until: now + 300, fetcher };
  }
  const jwk = cached.keys.find(key => key.kid === header.kid && key.kty === "RSA" && key.alg === "RS256");
  if (!jwk) throw new Error("Unknown signing key");
  const algorithm = { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" };
  const key = await crypto.subtle.importKey("jwk", jwk, algorithm, false, ["verify"]);
  if (!await crypto.subtle.verify(algorithm, key, bytes(parts[2]), new TextEncoder().encode(parts[0] + "." + parts[1]))) throw new Error("Invalid signature");
  return claim;
}
