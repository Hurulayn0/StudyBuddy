// Local-only authenticated rule/data-flow regressions. Never connects to production.
const assert=require('node:assert/strict'),{createRequire}=require('node:module');
const req=createRequire(require('node:path').resolve('functions/package.json'));
for(const h of [process.env.FIRESTORE_EMULATOR_HOST,process.env.FIREBASE_AUTH_EMULATOR_HOST])assert.match(h||'',/^127\.0\.0\.1:\d+$/);
const project='demo-studybuddy';req('firebase-admin/app').initializeApp({projectId:project});
const db=req('firebase-admin/firestore').getFirestore(),auth=req('firebase-admin/auth').getAuth();
const root=`projects/${project}/databases/(default)/documents`,base=`http://${process.env.FIRESTORE_EMULATOR_HOST}/v1/${root}`;
const str=stringValue=>({stringValue}),date=timestampValue=>({timestampValue}),arr=values=>({arrayValue:{values:values.map(str)}}),now=fieldPath=>({fieldPath,setToServerValue:'REQUEST_TIME'});
async function fixture(uid,role){await auth.createUser({uid,email:uid+'@example.test',password:'CriticalLocal123!'});await db.doc('users/'+uid).set({role});const r=await fetch(`http://${process.env.FIREBASE_AUTH_EMULATOR_HOST}/identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key=demo`,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email:uid+'@example.test',password:'CriticalLocal123!',returnSecureToken:true})});assert.equal(r.status,200);return(await r.json()).idToken;}
async function call(token,path,status,body){const r=await fetch(base+path,{method:body?'POST':'GET',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:body?JSON.stringify(body):undefined});const b=await r.json();assert.equal(r.status,status,JSON.stringify(b));return b;}
async function main(){const suffix=require('node:crypto').randomBytes(4).toString('hex'),t='critTeacher'+suffix,a='critStudent'+suffix,b='critOther'+suffix;
 const [tt,ta,tb]=await Promise.all([fixture(t,'teacher'),fixture(a,'student'),fixture(b,'student')]);
 await db.doc('directories/students').set({members:{[a]:{name:'A'},[b]:{name:'B'}}},{merge:true});
 for(const uid of[a,b]){await db.doc(`users/${t}/students/${uid}`).set({});await db.doc(`users/${uid}/teachers/${t}`).set({});}
 const due=new Date(Date.now()+86400000).toISOString(),id=require('node:crypto').randomBytes(10).toString('hex');
 const work={update:{name:root+`/users/${t}/coursework/${id}`,fields:{title:str('Standalone exam'),body:str('Actual task'),type:str('exam'),due:date(due),students:arr([a]),standalone:{booleanValue:true},completionStatus:str('assigned')}},currentDocument:{exists:false},updateTransforms:[now('createdAt')]};
 const notice={update:{name:root+`/users/${t}/announcements/${id}`,fields:{title:str('Standalone exam'),body:str('Actual task'),type:str('exam'),due:date(due),targets:arr([a]),linkKind:str('coursework'),linkId:str(id),status:str('queued')}},currentDocument:{exists:false},updateTransforms:[now('createdAt'),now('sentAt')]};
 await call(tt,':commit',200,{writes:[work,notice]});
 await call(tb,`/users/${t}/coursework/${id}`,403);
 await call(ta,`/users/${t}/coursework/${id}`,200);
 const query=uid=>({structuredQuery:{from:[{collectionId:'coursework'}],where:{compositeFilter:{op:'AND',filters:[{fieldFilter:{field:{fieldPath:'standalone'},op:'EQUAL',value:{booleanValue:true}}},{fieldFilter:{field:{fieldPath:'students'},op:'ARRAY_CONTAINS',value:str(uid)}}]}}}});
 assert.equal((await call(ta,`/users/${t}:runQuery`,200,query(a))).filter(r=>r.document).length,1);
 assert.equal((await call(tb,`/users/${t}:runQuery`,200,query(b))).filter(r=>r.document).length,0);
 const mark={update:{name:root+`/users/${a}/courseworkProgress/${t}/items/${id}`,fields:{done:{booleanValue:true}}},updateTransforms:[now('updatedAt')]};
 await call(ta,':commit',200,{writes:[mark]});await call(tb,':commit',403,{writes:[mark]});
 await db.doc(`users/${a}/teachers/${t}`).delete();
 const before={get:()=> 'draft'},after=await db.doc(`users/${t}/announcements/${id}`).get();
 process.env.FUNCTIONS_EMULATOR='true';const {deliverAnnouncement}=require('../functions/delivery');
 await deliverAnnouncement({data:{before,after},params:{teacherUid:t,announcementId:id}});
 await deliverAnnouncement({data:{before,after},params:{teacherUid:t,announcementId:id}});
 assert.equal((await db.collection(`users/${a}/inbox`).get()).size,1);assert.equal((await db.doc(`users/${a}/teachers/${t}`).get()).exists,true);assert.equal((await db.collection(`users/${b}/inbox`).get()).size,0);
 assert.equal((await db.collection(`users/${t}/coursework`).get()).size,1);assert.equal((await db.doc(`users/${t}/coursework/${id}`).get()).get('due').toDate().toISOString(),due);
 const invalid={...work,update:{...work.update,name:root+`/users/${t}/coursework/invalid`,fields:{...work.update.fields,lessonId:str('missing')}}};
 await call(tt,':commit',403,{writes:[invalid]});await call(ta,':commit',403,{writes:[invalid]});
 console.log('PASS: atomic standalone Exam/coursework, actual selected Tasks query, due date, own completion state, recipient isolation and replay without duplicate tasks/inboxes.');
}
main().catch(e=>{console.error(e.message);process.exitCode=1;}).finally(()=>db.terminate());