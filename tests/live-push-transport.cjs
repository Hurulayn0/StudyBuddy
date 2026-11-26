// Opt-in real FCM transport test, restricted to this project and a disposable emulator.
// No billing changes, service activation, rule deployment, or messages to existing users.
const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const assert = require('node:assert/strict');
const { execFileSync } = require('node:child_process');
const { createRequire } = require('node:module');
const req = createRequire(path.resolve('functions/package.json'));
const { initializeApp } = req('firebase-admin/app');
const { getAuth } = req('firebase-admin/auth');
const cliAuth = require(path.join(process.env.FIREBASE_CLI_ROOT, 'lib/auth'));
const project = 'studybuddy-78253';
const pkg = 'com.studybuddy.app';
const runner = `${pkg}.test/androidx.test.runner.AndroidJUnitRunner`;
const device = process.env.ANDROID_SERIAL || 'emulator-5556';
assert.match(device, /^emulator-\d+$/, 'Use a disposable Android emulator.');
const adbPath = path.join(process.env.LOCALAPPDATA, 'Android/Sdk/platform-tools/adb.exe');
const privateDir = path.resolve('verification/private');
const deviceDir = `/sdcard/Android/data/${pkg}/files/verification-private`;
const stateFile = path.join(privateDir, 'live-push-session.json');
const documentRoot = `projects/${project}/databases/(default)/documents`;
const firestoreUrl = `https://firestore.googleapis.com/v1/${documentRoot}`;
const freeSender = process.argv.includes('--free-sender');
const reportPrefix = freeSender ? 'free-live' : 'completion-live';
const report = { project, device, startedAt: new Date().toISOString(), scope: freeSender ? 'Authenticated teacher draft/queue → local free sender → real FCM → Android device; no Cloud Function' : 'Real FCM HTTP v1 transport; teacher Cloud Function is not exercised by this test', cases: [], cleanup: {} };
let state;
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms));
function adb(args, timeout = 120000) {
  return execFileSync(adbPath, ['-s', device, ...args], { encoding: 'utf8', timeout, stdio: ['ignore', 'pipe', 'pipe'] });
}
async function token() {
  const account = cliAuth.getGlobalDefaultAccount();
  assert.ok(account, 'Firebase CLI login is required');
  const result = await cliAuth.getAccessToken(account.tokens.refresh_token,
    ['https://www.googleapis.com/auth/cloud-platform', 'https://www.googleapis.com/auth/firebase']);
  return { access_token: result.access_token, expires_in: result.expires_in || 3600 };
}
async function http(url, method = 'GET', body) {
  const response = await fetch(url, { method, headers: { Authorization: `Bearer ${(await token()).access_token}`, 'Content-Type': 'application/json' }, body: body === undefined ? undefined : JSON.stringify(body) });
  const text = await response.text();
  const parsed = text ? JSON.parse(text) : {};
  if (!response.ok) throw new Error(`${method} ${new URL(url).hostname}: ${response.status} ${parsed.error?.message || ''}`);
  return parsed;
}
function value(item) {
  if (item instanceof Date) return { timestampValue: item.toISOString() };
  if (typeof item === 'string') return { stringValue: item };
  if (typeof item === 'boolean') return { booleanValue: item };
  if (typeof item === 'number') return { integerValue: String(item) };
  if (Array.isArray(item)) return { arrayValue: { values: item.map(value) } };
  throw new Error('Unsupported fixture value');
}
async function createDocument(relative, fields) {
  await http(`${firestoreUrl}:commit`, 'POST', { writes: [{ update: { name: `${documentRoot}/${relative}`, fields: Object.fromEntries(Object.entries(fields).map(([key, item]) => [key, value(item)])) }, currentDocument: { exists: false } }] });
}
function saveState() { fs.writeFileSync(stateFile, JSON.stringify(state, null, 2)); }
function instrument(phase) {
  const output = adb(['shell', 'am', 'instrument', '-w', '-e', 'class', `${pkg}.LivePushRegistrationTest`, '-e', 'liveTransport', 'true', '-e', 'livePhase', phase, runner], 150000);
  fs.writeFileSync(`verification/completion-live-${phase}.txt`, output);
  assert.match(output, /OK \(1 test\)/, `Live registration ${phase} failed; see its test log`);
}
function receipt(id) {
  try {
    const xml = adb(['exec-out', 'run-as', pkg, 'cat', 'shared_prefs/announcement_push_receipts.xml']);
    return xml.match(new RegExp(`name="${state.student.uid}/${id}" value="(\\d+)"`))?.[1];
  } catch { return undefined; }
}
async function waitForDelivery(id, messageName) {
  const messageId = messageName.split('/messages/')[1];
  const tag = `teacher_announcements:${state.student.uid}:${id}`;
  const deadline = Date.now() + 90000;
  while (Date.now() < deadline) {
    const logs = adb(['logcat', '-d', '-s', 'StudyBuddyFCM:I']);
    const callback = logs.includes(`received messageId=${messageId}`);
    const notifications = adb(['shell', 'dumpsys', 'notification', '--noredact']);
    const records = notifications.split('\n').filter(line => line.includes('NotificationRecord(') && line.includes(`tag=${tag} `));
    const receivedAt = receipt(id);
    if (callback && receivedAt && records.length === 1) return { callback: true, activeCount: 1, receiptTime: Number(receivedAt), observedAt: new Date().toISOString() };
    await sleep(500);
  }
  throw new Error(`Real FCM delivery was not confirmed for ${id}`);
}
function capture(label) {
  const remote = `/sdcard/Download/studybuddy-live-${label}.png`;
  adb(['shell', 'screencap', '-p', remote]);
  adb(['pull', remote, `verification/completion-live-${label}.png`]);
}
async function send(id) {
  return http(`https://fcm.googleapis.com/v1/projects/${project}/messages:send`, 'POST', { message: { token: state.token,
    data: { type: 'teacher_announcement', recipientUid: state.student.uid, announcementId: id }, android: { priority: 'HIGH', ttl: '120s' } } });
}
async function sendViaFreeWorker(label) {
  const id = crypto.randomBytes(10).toString('hex');
  const relative = 'users/' + state.teacher.uid + '/announcements/' + id;
  const fields = { title: 'StudyBuddy live verification ' + label, body: 'Free local sender isolated verification.', type: 'general', status: 'draft' };
  const config = JSON.parse(fs.readFileSync('app/google-services.json','utf8'));
  const key = config.client.find(c => c.client_info.android_client_info.package_name === pkg).api_key[0].current_key;
  const signIn = await fetch('https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=' + key, {
    method:'POST', headers:{'Content-Type':'application/json'}, body:JSON.stringify({email:state.teacher.email,password:state.teacher.password,returnSecureToken:true})
  });
  const signedIn = await signIn.json();
  assert.ok(signIn.ok && signedIn.idToken, 'Isolated teacher sign in failed');
  async function commit(writes) {
    const result=await fetch(firestoreUrl+':commit',{method:'POST',headers:{Authorization:'Bearer '+signedIn.idToken,'Content-Type':'application/json'},body:JSON.stringify({writes})});
    assert.equal(result.status,200,'Authenticated teacher write must satisfy live rules: '+await result.text());
  }
  await commit([{update:{name:documentRoot+'/'+relative,fields:Object.fromEntries(Object.entries(fields).map(([k,v])=>[k,value(v)]))},currentDocument:{exists:false},updateTransforms:[{fieldPath:'createdAt',setToServerValue:'REQUEST_TIME'}]}]);
  await commit([{update:{name:documentRoot+'/'+relative,fields:{status:value('queued')}},updateMask:{fieldPaths:['status']},updateTransforms:[{fieldPath:'sentAt',setToServerValue:'REQUEST_TIME'}]}]);
  report.authenticatedTeacherQueue = true;
  const output=execFileSync(process.execPath,['functions/local-sender.js','--once'], {encoding:'utf8',timeout:120000,env:{...process.env,SENDER_TEACHER_UID:state.teacher.uid}});
  fs.appendFileSync('verification/free-worker-delivery.txt',output);
  const delivered = await http(firestoreUrl+'/'+relative);
  assert.equal(delivered.fields.status.stringValue,'delivered');
  assert.equal(delivered.fields.pushAccepted.integerValue,'1');
  const attempts=await http(firestoreUrl+'/'+relative+'/pushAttempts');
  const name=attempts.documents?.find(d=>d.fields.status.stringValue==='accepted')?.fields.messageId?.stringValue;
  assert.ok(name,'Worker must record actual accepted FCM message');
  return {id:state.teacher.uid+'_'+id,name};
}
async function deliver(label, existingId) {
  const worker = freeSender && !existingId ? await sendViaFreeWorker(label) : null;
  const id = worker?.id || existingId || `${state.teacher.uid}_${crypto.randomBytes(10).toString('hex')}`;
  if (!existingId && !worker) await createDocument(`users/${state.student.uid}/inbox/${id}`, { title: `StudyBuddy live verification ${label}`, body: 'Isolated FCM transport verification; no existing student receives this message.', type: 'general', teacherUid: state.teacher.uid, sentAt: new Date(), verificationRun: state.run });
  const before = receipt(id);
  const start = Date.now();
  const result = worker || await send(id);
  console.log(`Real FCM ${label}: server accepted; waiting for the device callback and Android notification`);
  const observed = await waitForDelivery(id, result.name);
  if (existingId) assert.equal(String(observed.receiptTime), before, 'Duplicate push must preserve its original receipt timestamp');
  const item = { label, inboxId: id, fcmMessage: result.name, observationLatencyMs: Date.now() - start, ...observed };
  report.cases.push(item);
  capture(label);
  console.log(`PASS: real FCM ${label}, callback and one active Android notification verified`);
  return id;
}
async function cleanup(auth) {
  if (!state) return;
  if (state.configPushed) {
    try { instrument('cleanup'); report.cleanup.deviceSignedOut = true; }
    catch (error) { report.cleanup.deviceError = error.message; }
  }
  const collections = { student: ['devices', 'inbox', 'teachers'], teacher: ['students', 'lessons', 'announcements', 'devices'] };
  for (const role of ['student', 'teacher']) {
    const user = state[role];
    if (!user?.created) continue;
    assert.ok(user.uid.startsWith(`sbverify_${state.run}_`));
    for (const collection of collections[role]) {
      const list = await http(`${firestoreUrl}/users/${user.uid}/${collection}?pageSize=100`);
      for (const doc of list.documents || []) {
        if (collection === 'announcements') {
          const attempts = await http('https://firestore.googleapis.com/v1/'+doc.name+'/pushAttempts');
          for (const attempt of attempts.documents || []) await http('https://firestore.googleapis.com/v1/'+attempt.name, 'DELETE');
        }
        await http('https://firestore.googleapis.com/v1/'+doc.name, 'DELETE');
      }
    }
    await http(`${firestoreUrl}/users/${user.uid}`, 'DELETE');
    try { await auth.deleteUser(user.uid); } catch (error) { if (error.code !== 'auth/user-not-found') throw error; }
  }
  report.cleanup.testAccountsAndDocumentsRemoved = true;
  for (const file of [stateFile, path.join(privateDir, 'live-config.json')]) if (fs.existsSync(file)) fs.unlinkSync(file);
}
async function main() {
  const credential = { getAccessToken: token };
  const app = initializeApp({ projectId: project, credential }, 'isolated-live-transport');
  const auth = getAuth(app);
  fs.mkdirSync(privateDir, { recursive: true });
  if (process.argv.includes('--cleanup')) {
    state = JSON.parse(fs.readFileSync(stateFile, 'utf8'));
    await cleanup(auth);
    fs.writeFileSync('verification/completion-live-cleanup.json', JSON.stringify(report.cleanup, null, 2));
    return;
  }
  assert.ok(!fs.existsSync(stateFile), 'An unfinished live test exists. Run this script with --cleanup first.');
  const run = crypto.randomBytes(12).toString('hex');
  state = { run, project };
  saveState();
  try {
    for (const role of ['teacher', 'student']) {
      const user = { uid: `sbverify_${run}_${role}`, email: `sbverify-${run}-${role}@example.invalid`, password: crypto.randomBytes(24).toString('base64url') + '!Aa1' };
      await auth.createUser({ uid: user.uid, email: user.email, password: user.password, emailVerified: true });
      user.created = true; state[role] = user; saveState();
      await createDocument(`users/${user.uid}`, { role, verificationRun: run });
    }
    await createDocument(`users/${state.teacher.uid}/students/${state.student.uid}`, {});
    await createDocument(`users/${state.student.uid}/teachers/${state.teacher.uid}`, {});
    const config = { uid: state.student.uid, email: state.student.email, password: state.student.password };
    const configPath = path.join(privateDir, 'live-config.json');
    fs.writeFileSync(configPath, JSON.stringify(config));
    adb(['shell', 'mkdir', '-p', deviceDir]);
    adb(['push', configPath, `${deviceDir}/live-config.json`]);
    state.configPushed = true; saveState();
    instrument('prepare');
    const registration = JSON.parse(adb(['shell', 'cat', `${deviceDir}/registration.json`]));
    assert.equal(registration.uid, state.student.uid);
    state.token = registration.token; saveState();
    report.tokenDigest = crypto.createHash('sha256').update(state.token).digest('hex').slice(0, 16);
    let registered = false;
    for (let attempt = 0; attempt < 20; attempt++) {
      const devices = await http(`${firestoreUrl}/users/${state.student.uid}/devices`);
      registered = devices.documents?.some(doc => doc.fields?.token?.stringValue === state.token) || false;
      if (registered) break;
      await sleep(500);
    }
    report.automaticDeviceRegistration = registered;
    if (freeSender) assert.ok(registered, 'Production device registration must succeed');
    adb(['shell', 'am', 'start', '-W', '-n', `${pkg}/.MainActivity`]);
    await sleep(1000);
    await deliver('foreground');
    adb(['shell', 'am', 'start', '-W', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.HOME']);
    await sleep(500);
    const background = await deliver('background');
    await deliver('duplicate', background);
    adb(['shell', 'am', 'kill', pkg]);
    await sleep(1000);
    let pid = '';
    try { pid = adb(['shell', 'pidof', pkg]).trim(); } catch {}
    if (pid) { assert.match(pid, /^\d+$/); adb(['shell', 'run-as', pkg, 'kill', '-9', pid]); await sleep(500); }
    let remaining = '';
    try { remaining = adb(['shell', 'pidof', pkg]).trim(); } catch {}
    assert.equal(remaining, '', 'The closed-process case requires the app process to be absent');
    report.processAbsentBeforeClosedSend = true;
    await deliver('closed-process');
    // Start a fresh single visible notification for an actual system-panel tap.
    instrument('prepare');
    adb(['shell', 'am', 'start', '-W', '-n', `${pkg}/.MainActivity`]);
    adb(['shell', 'am', 'start', '-W', '-a', 'android.intent.action.MAIN', '-c', 'android.intent.category.HOME']);
    await deliver('panel-tap');
    adb(['shell', 'cmd', 'statusbar', 'expand-notifications']);
    await sleep(600);
    adb(['shell', 'uiautomator', 'dump', '/sdcard/Download/studybuddy-live-panel.xml']);
    const panel = adb(['shell', 'cat', '/sdcard/Download/studybuddy-live-panel.xml']);
    const bounds = panel.match(/<node\b[^>]*\btext="New teacher announcement"[^>]*\bbounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"/);
    assert.ok(bounds, 'The real notification title must be visible in the system panel');
    const x = Math.floor((Number(bounds[1]) + Number(bounds[3])) / 2);
    const y = Math.floor((Number(bounds[2]) + Number(bounds[4])) / 2);
    adb(['shell', 'input', 'tap', String(x), String(y)]);
    let detail = '';
    for (let attempt = 0; attempt < 10; attempt++) {
      await sleep(1000);
      adb(['shell', 'uiautomator', 'dump', '/sdcard/Download/studybuddy-live-detail.xml']);
      detail = adb(['shell', 'cat', '/sdcard/Download/studybuddy-live-detail.xml']);
      if (detail.includes('StudyBuddy live verification panel-tap')) break;
    }
    report.physicalPanelTapOpenedInboxRecord = detail.includes('StudyBuddy live verification panel-tap');
    capture('opened-detail');
    assert.ok(report.physicalPanelTapOpenedInboxRecord, 'The live inbox record did not open after tapping the system notification');
    adb(['shell', 'input', 'keyevent', '4']);
    report.transportPassed = true;
  } catch (error) {
    report.failure = error.message;
    process.exitCode = 1;
  } finally {
    try { await cleanup(auth); } catch (error) { report.cleanup.error = error.message; process.exitCode = 1; }
    report.finishedAt = new Date().toISOString();
    fs.writeFileSync('verification/'+reportPrefix+'-transport.json', JSON.stringify(report, null, 2));
    console.log(JSON.stringify(report, null, 2));
  }
}
main().catch(error => { console.error(error.message); process.exitCode = 1; });