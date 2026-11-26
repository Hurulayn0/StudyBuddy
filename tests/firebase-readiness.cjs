// Read-only readiness check. Reuses Firebase CLI OAuth; never prints or writes tokens.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const project = 'studybuddy-78253';
const number = '703399211475';
const root = process.env.FIREBASE_CLI_ROOT;
assert.ok(root, 'Set FIREBASE_CLI_ROOT to the installed firebase-tools directory.');
const auth = require(path.join(root, 'lib/auth'));
async function main() {
  const account = auth.getGlobalDefaultAccount();
  assert.ok(account, 'Firebase CLI login is required.');
  const token = await auth.getAccessToken(account.tokens.refresh_token, [
    'https://www.googleapis.com/auth/cloud-platform', 'https://www.googleapis.com/auth/firebase',
  ]);
  const checks = {};
  async function get(name, url, select = body => body) {
    const response = await fetch(url, { headers: { Authorization: `Bearer ${token.access_token}` } });
    const body = await response.json();
    checks[name] = { status: response.status, ...(response.ok ? { result: select(body) } : {
      error: { code: body.error?.code, message: body.error?.message, details: body.error?.details },
    }) };
    return response.ok ? body : null;
  }
  await get('billing', `https://cloudbilling.googleapis.com/v1/projects/${project}/billingInfo`, b => ({ billingEnabled: b.billingEnabled, billingAccountName: b.billingAccountName }));
  await get('database', `https://firestore.googleapis.com/v1/projects/${project}/databases/(default)`, b => ({ name: b.name, locationId: b.locationId, type: b.type, deleteProtectionState: b.deleteProtectionState }));
  await get('services', `https://serviceusage.googleapis.com/v1/projects/${number}/services?filter=state:ENABLED&pageSize=200`, b => ({ names: b.services?.map(s => s.config.name), nextPageToken: b.nextPageToken }));
  await get('functions', `https://cloudfunctions.googleapis.com/v2/projects/${project}/locations/-/functions`, b => ({ functions: b.functions?.map(f => ({ name: f.name, state: f.state, runtime: f.buildConfig?.runtime })), unreachable: b.unreachable }));
  await get('auth', `https://identitytoolkit.googleapis.com/admin/v2/projects/${project}/config`, b => ({ emailSignIn: b.signIn?.email, anonymousSignIn: b.signIn?.anonymous }));
  const release = await get('rulesRelease', `https://firebaserules.googleapis.com/v1/projects/${project}/releases/cloud.firestore`);
  if (release?.rulesetName) await get('rulesSource', `https://firebaserules.googleapis.com/v1/${release.rulesetName}`, b => ({ source: b.source }));
  await get('indexes', `https://firestore.googleapis.com/v1/projects/${project}/databases/(default)/collectionGroups/-/indexes`);
  const report = { project, checkedAt: new Date().toISOString(), checks };
  fs.mkdirSync('verification', { recursive: true });
  fs.writeFileSync('verification/completion-cloud-readiness.json', JSON.stringify(report, null, 2));
  console.log(JSON.stringify(report, null, 2));
}
main().catch(error => { console.error(error.message); process.exitCode = 1; });