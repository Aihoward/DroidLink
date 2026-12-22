import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { before, beforeEach, after, test } from "node:test";
import { initializeTestEnvironment, assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { ref, set, get, update, remove, query, orderByKey, limitToFirst, serverTimestamp } from "firebase/database";

const A = "a".repeat(28), B = "b".repeat(28), C = "c".repeat(28);
const path = (uid, other) => `friendLinks/${uid}/${other}`;
let env, a, b, c, guest;
const write = (db, changes) => update(ref(db), changes);
const read = async (db, key) => (await get(ref(db, key))).val();
const send = (db, from, to) => {
  const edge = {sender:from, recipient:to, status:"pending", createdAt:serverTimestamp()};
  return write(db, {
    [path(from,to)]:edge, [path(to,from)]:edge,
    ["friendSends/"+from]:{peer:to, at:serverTimestamp(), count:1, since:serverTimestamp()}
  });
};
const accept = (db, edge) => {
  const next = {...edge, status:"accepted"};
  return write(db, {[path(edge.sender,edge.recipient)]:next,[path(edge.recipient,edge.sender)]:next});
};
const block = (db, me, other) => write(db,{
  ["friendBlocks/"+me+"/"+other]:true, [path(me,other)]:null, [path(other,me)]:null,
  ["friendInvites/"+me+"/"+other]:null, ["friendInvites/"+other+"/"+me]:null
});
before(async () => {
  env = await initializeTestEnvironment({
    projectId:"demo-droidlink-default-rtdb",
    database:{rules:await readFile(new URL("../../database.rules.json", import.meta.url), "utf8")}
  });
  [a,b,c]=[A,B,C].map(id=>env.authenticatedContext(id).database());
  guest=env.unauthenticatedContext().database();
});
beforeEach(async () => {
  await env.clearDatabase();
  for (const [db,id] of [[a,A],[b,B],[c,C]]) {
    await set(ref(db,"friendProfiles/"+id),{displayName:id[0],revision:1});
  }
});
after(async () => {await env?.cleanup()});

test("crossed sends commit one symmetric request and only recipient can accept",async()=>{
  const results=await Promise.allSettled([send(a,A,B),send(b,B,A)]);
  assert.equal(results.filter(x=>x.status==="fulfilled").length,1);
  const edge=await read(a,path(A,B));
  assert.deepEqual(edge,await read(b,path(B,A)));
  assert.equal(edge.status,"pending");
  await assertFails(accept(c,edge));
  await assertFails(accept(edge.sender===A?a:b,edge));
  await assertSucceeds(accept(edge.sender===A?b:a,edge));
  assert.equal((await read(a,path(A,B))).status,"accepted");
  assert.deepEqual(await read(a,path(A,B)),await read(b,path(B,A)));
});
test("block wins against concurrent accept and unlink survives unblock",async()=>{
  await send(a,A,B);
  const edge=await read(b,path(B,A));
  const [blocked]=await Promise.allSettled([block(a,A,B),accept(b,edge)]);
  assert.equal(blocked.status,"fulfilled");
  assert.equal(await read(b,path(B,A)),null);
  await assertFails(send(b,B,A));
  await remove(ref(a,"friendBlocks/"+A+"/"+B));
  assert.equal(await read(a,path(A,B)),null);
  await assertSucceeds(send(b,B,A));
});
test("reject unauthenticated, unrelated, self, forged, one-sided and missing-user changes",async()=>{
  await assertFails(send(guest,A,B));
  await assertFails(send(c,A,B));
  await assertFails(send(a,A,A));
  await assertFails(send(a,A,"x".repeat(28)));
  await assertFails(set(ref(a,path(A,B)),{sender:A,recipient:B,status:"pending",createdAt:serverTimestamp()}));
  await assertFails(accept(a,{sender:A,recipient:B,createdAt:serverTimestamp()}));
  await send(a,A,B);
  await assertFails(get(ref(c,path(A,B))));
  await assertFails(remove(ref(a,path(A,B))));
  await assertFails(remove(ref(c,path(B,A))));
});
test("ordinary six-digit room signaling remains independent",async()=>{
  await assertSucceeds(set(ref(guest,"rooms/123456"),{status:"waiting"}));
  await assertSucceeds(get(ref(guest,"rooms/123456")));
  await assertFails(get(ref(guest,"rooms")));
  await assertSucceeds(remove(ref(guest,"rooms/123456")));
});

import { rules } from "./rules.mjs";
test("checked-in rules match their source", async()=>{
  const source = await readFile(new URL("../../database.rules.json",import.meta.url),"utf8");
  assert.deepEqual(JSON.parse(source),{rules});
});

const unlink = (db, me, other, edge) => write(db,{
  [path(me,other)]:null,[path(other,me)]:null,
  ["friendRemovals/"+me]:{peer:other,at:serverTimestamp(),createdAt:edge.createdAt,status:edge.status},
  ["friendInvites/"+me+"/"+other]:null,["friendInvites/"+other+"/"+me]:null
});
for (const action of ["cancel","decline","remove"]) {
  test(action+" removes both views and preserves the sender cooldown",async()=>{
    await send(a,A,B);
    const pending=await read(a,path(A,B));
    if(action==="remove") {
      await accept(b,pending);
      await assertFails(unlink(a,A,B,pending));
    }
    const latest=await read(b,path(B,A));
    await assertFails(unlink(a,A,B,{...latest,createdAt:latest.createdAt-1}));
    if(action==="cancel") await unlink(a,A,B,latest);
    else await unlink(b,B,A,latest);
    assert.equal(await read(a,path(A,B)),null);
    assert.equal(await read(b,path(B,A)),null);
    await assertFails(remove(ref(a,"friendSends/"+A)));
    await assertFails(send(a,A,C));
  });
}

test("owner-only paged lists, no cross-user writes or opt-out bypass",async()=>{
  await assertFails(set(ref(c,"friendProfiles/"+A),{displayName:"fake",revision:2}));
  await assertFails(set(ref(c,"friendPrefs/"+B+"/requests"),false));
  await set(ref(b,"friendPrefs/"+B+"/requests"),false);
  await assertFails(send(a,A,B));
  await set(ref(b,"friendPrefs/"+B+"/requests"),true);
  await send(a,A,B);
  await assertFails(send(a,A,B));
  await assertFails(send(b,B,A));
  const list=(db,uid,n)=>get(query(ref(db,"friendLinks/"+uid),orderByKey(),limitToFirst(n)));
  await assertFails(get(ref(a,"friendLinks/"+A)));
  await assertFails(list(c,A,26));
  await assertFails(list(a,A,27));
  assert.equal((await list(a,A,26)).size,1);
  await assertFails(set(ref(b,"friendBlocks/"+B+"/"+A),true));
  await block(b,B,A);
  await assertFails(remove(ref(a,"friendBlocks/"+B+"/"+A)));
  await assertFails(get(ref(a,"friendBlocks/"+B+"/"+A)));
});
test("daily request count is enforced in addition to the cooldown",async()=>{
  await env.withSecurityRulesDisabled(async ctx=>{
    await set(ref(ctx.database(),"friendSends/"+A),{peer:C,since:Date.now()-7000000,at:Date.now()-70000,count:20});
  });
  await assertFails(send(a,A,B));
  await assertFails(set(ref(a,"friendSends/"+A),{at:serverTimestamp(),peer:B,since:Date.now()-7000000,count:21}));
});
test("private exact lookup requires a fresh server-timed pass",async()=>{
  const lookup=(term)=>set(ref(a,"friendSearch/"+A),{term,at:serverTimestamp()});
  await assertFails(get(ref(a,"friendProfiles")));
  await assertFails(get(ref(a,"friendProfiles/"+B)));
  await assertFails(lookup("bob"));
  await lookup(B);
  assert.equal((await read(a,"friendProfiles/"+B)).displayName,"b");
  await assertFails(get(ref(a,"friendProfiles/"+C)));
  await assertFails(lookup(C));
  await assertFails(remove(ref(a,"friendSearch/"+A)));
  await block(b,B,A);
  await assertFails(get(ref(a,"friendProfiles/"+B)));
});
test("unique exact handles are atomic, immutable and obey blocks",async()=>{
  const reserve=(db,id)=>write(db,{["friendProfiles/"+id+"/handle"]:"pilot", "friendHandles/pilot":id});
  await assertFails(set(ref(b,"friendProfiles/"+B+"/handle"),"pilot"));
  await assertFails(set(ref(a,"friendHandles/pilot"),A));
  const result=await Promise.allSettled([reserve(a,A),reserve(b,B)]);
  assert.equal(result.filter(r=>r.status==="fulfilled").length,1);
  const [winner,db]=result[0].status==="fulfilled"?[A,a]:[B,b];
  await assertFails(remove(ref(db,"friendProfiles/"+winner+"/handle")));
  await assertFails(get(ref(c,"friendHandles/pilot")));
  await set(ref(c,"friendSearch/"+C),{term:"@pilot",at:serverTimestamp()});
  assert.equal(await read(c,"friendHandles/pilot"),winner);
  assert.equal((await read(c,"friendProfiles/"+winner)).handle,"pilot");
  await block(db,winner,C);
  await assertFails(get(ref(c,"friendHandles/pilot")));
  await assertFails(get(ref(c,"friendProfiles/"+winner)));
});
test("accepted-only multi-device presence, rename, visibility and block revocation",async()=>{
  const key="friendPresence/"+B, session="s".repeat(32);
  const live=device=>set(ref(b,key+"/"+device),{state:"online",at:serverTimestamp()});
  await send(a,A,B);
  await live(session);
  await assertFails(get(ref(a,key)));
  await accept(b,await read(b,path(B,A)));
  await live(A);
  await remove(ref(b,key+"/"+session));
  assert.equal((await read(a,key))[A].state,"online");
  await assertFails(get(ref(c,key)));
  await assertFails(set(ref(c,key+"/"+C),{state:"online",at:serverTimestamp()}));
  await update(ref(b,"friendProfiles/"+B),{displayName:"New player",revision:2});
  await assertFails(update(ref(b,"friendProfiles/"+B),{displayName:"stale",revision:2}));
  assert.equal((await read(a,"friendProfiles/"+B)).displayName,"New player");
  await set(ref(b,"friendPrefs/"+B+"/visible"),false);
  await assertFails(get(ref(a,key)));
  await block(b,B,A);
  await assertFails(get(ref(a,key)));
  await assertFails(get(ref(a,"friendProfiles/"+B)));
  await assertFails(set(ref(a,"friendInvites/"+B+"/"+A),{roomCode:"123456",createdAt:serverTimestamp()}));
});

import { initializeApp, deleteApp } from "firebase/app";
import { getAuth, connectAuthEmulator, signInAnonymously, linkWithCredential, EmailAuthProvider,
  signOut, signInWithEmailAndPassword, sendEmailVerification, applyActionCode, reload } from "firebase/auth";
import { getDatabase, connectDatabaseEmulator } from "firebase/database";
test("an anonymous graph survives credential linking, verification, sign-out and a new client",async()=>{
  assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST,"127.0.0.1:9099");
  assert.equal(process.env.FIREBASE_DATABASE_EMULATOR_HOST,"127.0.0.1:9000");
  const projectId="demo-droidlink";
  const endpoint="http://127.0.0.1:9099";
  const createDevice=(name)=>{
    const app=initializeApp({projectId,apiKey:"demo-only",databaseURL:"https://demo-droidlink-default-rtdb.firebaseio.com"},name);
    const auth=getAuth(app);
    connectAuthEmulator(auth,endpoint,{disableWarnings:true});
    const db=getDatabase(app);
    connectDatabaseEmulator(db,"127.0.0.1",9000);
    return {app,auth,db};
  };
  const first=createDevice("first"),second=createDevice("second");
  try {
    const {user}=await signInAnonymously(first.auth);
    const uid=user.uid;
    await set(ref(first.db,"friendProfiles/"+uid),{displayName:"Pilot",revision:1});
    await send(first.db,uid,A);
    await accept(a,await read(a,path(A,uid)));
    const email=uid.toLowerCase()+"@example.invalid", password="demo-"+uid;
    await linkWithCredential(user,EmailAuthProvider.credential(email,password));
    assert.equal(first.auth.currentUser.uid,uid);
    await sendEmailVerification(user);
    const response=await fetch(endpoint+"/emulator/v1/projects/"+projectId+"/oobCodes");
    const item=(await response.json()).oobCodes.find(o=>o.email===email);
    await applyActionCode(first.auth,item.oobCode);
    await reload(user);
    assert.equal(user.emailVerified,true);
    await signOut(first.auth);
    await assertFails(get(ref(first.db,path(uid,A))));
    const result=await signInWithEmailAndPassword(second.auth,email,password);
    assert.equal(result.user.uid,uid);
    assert.equal((await read(second.db,path(uid,A))).status,"accepted");
    assert.equal((await read(second.db,"friendProfiles/"+uid)).displayName,"Pilot");
  } finally {
    await Promise.all([deleteApp(first.app),deleteApp(second.app)]);
  }
});
