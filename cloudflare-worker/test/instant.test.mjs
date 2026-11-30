import assert from "node:assert/strict";
import { test } from "node:test";
import { verifyIdToken } from "../src/id-token.mjs";
import { instantDelivery } from "../src/instant.mjs";
import worker from "../src/index.mjs";
const project = "studybuddy-78253", now = 1800000000;

test("Firebase identity verification rejects forged, expired and foreign-project tokens", async () => {
  const algorithm = {name:"RSASSA-PKCS1-v1_5",hash:"SHA-256",modulusLength:2048,publicExponent:new Uint8Array([1,0,1])};
  const keys = await crypto.subtle.generateKey(algorithm,true,["sign","verify"]);
  const jwk = {...await crypto.subtle.exportKey("jwk",keys.publicKey),kid:"valid",alg:"RS256"};
  const fetcher = async (url, init) => { assert.equal(init.redirect, "manual"); return Response.json({keys:[jwk]}); };
  const claims = {aud:project,iss:"https://securetoken.google.com/"+project,sub:"teacher",iat:now-30,auth_time:now-60,exp:now+3600};
  const encode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  async function signed(change={},header={}) {
    const body = encode({alg:"RS256",kid:"valid",...header})+"."+encode({...claims,...change});
    const signature = await crypto.subtle.sign(algorithm,keys.privateKey,Buffer.from(body));
    return body+"."+Buffer.from(signature).toString("base64url");
  }
  const verify = token => verifyIdToken(token,project,{fetcher,now});
  assert.equal((await verify(await signed())).sub,"teacher");
  for(const change of [{exp:now},{aud:"other-project"},{iss:"https://evil.test"},{sub:""},{iat:now+1},{auth_time:now+1}]) await assert.rejects(verify(await signed(change)));
  await assert.rejects(verify(await signed({}, {alg:"none"})));
  await assert.rejects(verify(await signed({}, {kid:"unknown"})));
  const good = await signed(), parts=good.split(".");
  parts[1]=encode({...claims,sub:"anotherTeacher"});
  await assert.rejects(verify(parts.join(".")));
});

test("HTTP endpoint fails closed before accessing service credentials", async () => {
  const url="https://worker.test/v1/announcements/AbCdEfGhIjKlMnOpQrSt/deliver",env={FIREBASE_PROJECT_ID:project};
  assert.equal((await worker.fetch(new Request(url,{method:"POST"}),env,{})).status,401);
  assert.equal((await instantDelivery(new Request(url),env)).status,405);
  assert.equal((await instantDelivery(new Request("https://worker.test/v1/announcements/../deliver",{method:"POST"}),env)).status,404);
  assert.equal((await instantDelivery(new Request(url,{method:"POST",headers:{Authorization:"Bearer forged.token.here"}}),env)).status,401);
});
