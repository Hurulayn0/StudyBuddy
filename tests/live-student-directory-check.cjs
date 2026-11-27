// Read-only live regression check: never prints user IDs, email addresses or credentials.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { createRequire } = require('node:module');
const req = createRequire(path.resolve('functions/package.json'));
const project = 'studybuddy-78253';
const cliAuth = require(path.join(process.env.FIREBASE_CLI_ROOT, 'lib/auth'));
async function credential() {
  const account = cliAuth.getGlobalDefaultAccount();
  assert.ok(account, 'Firebase CLI login required');
  const t = await cliAuth.getAccessToken(account.tokens.refresh_token, [
    'https://www.googleapis.com/auth/cloud-platform','https://www.googleapis.com/auth/firebase']);
  return {access_token:t.access_token,expires_in:3600};
}
async function request(url, method='GET', body) {
  const r=await fetch(url,{method,headers:{Authorization:'Bearer '+(await credential()).access_token,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});
  assert.ok(r.ok, 'Read-only check failed: '+r.status+' '+new URL(url).hostname);
  return r.json();
}
async function main() {
  const {initializeApp}=req('firebase-admin/app');
  const {getAuth}=req('firebase-admin/auth');
  const app=initializeApp({projectId:project,credential:{getAccessToken:credential}},'directory-check');
  const base='https://firestore.googleapis.com/v1/projects/'+project+'/databases/(default)/documents';
  const profiles=await request(base+':runQuery','POST',{structuredQuery:{from:[{collectionId:'users'}],select:{fields:[{fieldPath:'role'}]},where:{fieldFilter:{field:{fieldPath:'role'},op:'EQUAL',value:{stringValue:'student'}}}}});
  const ids=new Set(profiles.filter(r=>r.document).map(r=>r.document.name.split('/').pop()));
  const expected=new Map(); let next;
  do {const page=await getAuth(app).listUsers(1000,next);for(const u of page.users)if(ids.has(u.uid)&&!u.disabled)expected.set(u.uid,u.email||'');next=page.pageToken;}while(next);
  const document=await request(base+'/directories/students');
  const members=document.fields?.members?.mapValue?.fields||{};
  const actual=Object.keys(members);
  const report={project,checkedAt:new Date().toISOString(),expectedActiveStudents:expected.size,directoryStudents:actual.length,missing:[...expected.keys()].filter(id=>!members[id]).length,unexpected:actual.filter(id=>!expected.has(id)).length,emailMismatches:[...expected].filter(([id,email])=>members[id]?.mapValue?.fields?.email?.stringValue!==email).length};
  const release=await request('https://firebaserules.googleapis.com/v1/projects/'+project+'/releases/cloud.firestore');
  const rules=await request('https://firebaserules.googleapis.com/v1/'+release.rulesetName);
  const normalize=s=>s.replace(/\r\n/g,'\n').trim();
  report.rulesMatch=normalize(rules.source.files[0].content)===normalize(fs.readFileSync('firestore.rules','utf8'));
  report.billingEnabled=(await request('https://cloudbilling.googleapis.com/v1/projects/'+project+'/billingInfo')).billingEnabled;
  fs.writeFileSync('verification/student-directory-live-check.json',JSON.stringify(report,null,2));
  console.log(JSON.stringify(report,null,2));
  assert.ok(report.expectedActiveStudents>0,'No active account with a provisioned student role exists');
  assert.equal(report.missing+report.unexpected+report.emailMismatches,0,'UID directory does not match active student profiles');
  assert.equal(report.rulesMatch,true);assert.equal(report.billingEnabled,false);
  console.log('PASS: live directory maps active student UIDs and emails; rules deployed; billing disabled.');
}
main().catch(e=>{console.error(e.message);process.exitCode=1;});