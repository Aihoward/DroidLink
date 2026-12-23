import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
import { before, beforeEach, after, test } from "node:test";
import { initializeTestEnvironment, assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { ref, set, get, update, remove, query, orderByChild, limitToLast, orderByKey, limitToFirst, startAt, endAt, serverTimestamp, onDisconnect, goOffline, goOnline } from "firebase/database";

const A = "a".repeat(28), B = "b".repeat(28), C = "c".repeat(28);
const path = (uid, other) => `friendLinks/${uid}/${other}`;
let env, a, b, c, guest;
const write = (db, changes) => update(ref(db), changes);
const read = async (db, key) => (await get(ref(db, key))).val();
const send = (db, from, to) => {
  const edge = {sender:from, recipient:to, status:"pending", createdAt:serverTimestamp(), updatedAt:serverTimestamp()};
  return write(db, {
    [path(from,to)]:edge, [path(to,from)]:edge,
    ["friendSends/"+from]:{peer:to, at:serverTimestamp(), count:1, since:serverTimestamp()}
  });
};
const accept = (db, edge) => {
  const next = {...edge, status:"accepted", updatedAt:serverTimestamp()};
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
  const recent=db=>get(query(ref(db,key),orderByChild("at"),limitToLast(5)));
  const live=device=>set(ref(b,key+"/"+device),{state:"online",at:serverTimestamp()});
  await send(a,A,B);
  await live(session);
  await assertFails(recent(a));
  await accept(b,await read(b,path(B,A)));
  await live(A);
  await remove(ref(b,key+"/"+session));
  await assertFails(get(ref(a,key)));
  await assertFails(get(query(ref(a,key),orderByChild("at"),limitToLast(6))));
  assert.equal((await recent(a)).val()[A].state,"online");
  await assertFails(recent(c));
  await assertFails(set(ref(c,key+"/"+C),{state:"online",at:serverTimestamp()}));
  await update(ref(b,"friendProfiles/"+B),{displayName:"New player",revision:2});
  await assertFails(update(ref(b,"friendProfiles/"+B),{displayName:"stale",revision:2}));
  assert.equal((await read(a,"friendProfiles/"+B)).displayName,"New player");
  await set(ref(b,"friendPrefs/"+B+"/visible"),false);
  await assertFails(recent(a));
  await block(b,B,A);
  await assertFails(recent(a));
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

const code="012345", base="friendRooms/"+code, instance="i".repeat(32);
const meta={host:A,instance,createdAt:serverTimestamp(),appVersion:"4.1",protocolVersion:1};
const invitePath=id=>"friendInvites/"+id+"/"+A;
async function createProtected(){
  await set(ref(a,base+"/meta"),meta);
  await set(ref(a,base+"/live"),serverTimestamp());
  for (const n of [2,3,4]) await set(ref(a,base+"/slots/"+n+"/offer"),"placeholder sdp offer "+n);
}
const offerInvite=(to=B,db=a)=>write(db,{
  [invitePath(to)]:{roomCode:code,instance,createdAt:serverTimestamp()},
  ["friendInviteRate/"+A]:{peer:to,at:serverTimestamp()}
});
async function befriend(){
  await send(a,A,B);
  await accept(b,await read(b,path(B,A)));
}
async function claimSeat(db,id,n,extra={}) {
  const invite=await read(db,invitePath(id));
  const joinerId=id+n;
  return write(db,{
    [base+"/claims/"+n]:{uid:id,joinerId,inviteAt:invite.createdAt,claimedAt:serverTimestamp(),
      appVersion:"4.1",protocolVersion:1,displayName:id[0],...extra},
    ["friendSeats/"+id]:{code,slot:String(n),joinerId}, [invitePath(id)+"/joined"]:true
  });
}
test("only a current host can send, cancel or delegate a protected seat",async()=>{
  await befriend();
  await assertFails(offerInvite());
  await createProtected();
  await assertFails(offerInvite(B,c));
  await assertFails(get(ref(guest,base+"/meta")));
  await assertFails(get(ref(b,base+"/claims")));
  await assertFails(offerInvite(C));
  await offerInvite();
  await assertFails(offerInvite());
  await assertFails(get(ref(c,invitePath(B))));
  await assertFails(get(ref(b,base+"/slots/2/offer")));
  await assertFails(claimSeat(b,B,2,{appVersion:"4.0"}));
  await assertFails(claimSeat(b,B,2,{protocolVersion:2}));
  await assertFails(claimSeat(b,B,1));
  await assertFails(claimSeat(b,B,5));
  await assertFails(set(ref(b,invitePath(B)+"/joined"),true));
  await claimSeat(b,B,2);
  await assertFails(claimSeat(b,B,3));
  await assertSucceeds(get(ref(b,base+"/slots/2/offer")));
  await assertFails(get(ref(b,base+"/slots/3/offer")));
  await assertFails(set(ref(b,base+"/slots/2/offer"),"not authorized to offer"));
  await set(ref(b,base+"/slots/2/answer"),"placeholder sdp answer");
  await assertFails(remove(ref(c,base+"/claims/2")));
  await assertFails(remove(ref(b,"friendSeats/"+B)));
  await write(b,{[base+"/claims/2"]:null,["friendSeats/"+B]:null});
  await assertFails(get(ref(b,base+"/slots/2/offer")));
  await remove(ref(a,base));
});
for(const event of ["cancel","decline","expired","blocked","closed","reused","quiet","full"]){
  test(event+" cannot consume a seat",async()=>{
    await befriend();
    await createProtected();
    await offerInvite();
    const old=await read(b,invitePath(B));
    switch(event) {
      case "cancel": await remove(ref(a,invitePath(B))); break;
      case "decline": await remove(ref(b,invitePath(B))); break;
      case "expired": await env.withSecurityRulesDisabled(ctx=>set(ref(ctx.database(),invitePath(B)+"/createdAt"),Date.now()-121000)); break;
      case "blocked": await block(a,A,B); break;
      case "closed": await remove(ref(a,base)); break;
      case "reused": await remove(ref(a,base)); await set(ref(a,base+"/meta"),{...meta,instance:B}); break;
      case "quiet": await set(ref(b,"friendPrefs/"+B+"/quiet"),true); break;
      case "full": await env.withSecurityRulesDisabled(ctx=>set(ref(ctx.database(),base+"/claims"),{2:{uid:C},3:{uid:C},4:{uid:C}})); break;
    }
    await assertFails(write(b,{
      [base+"/claims/2"]:{uid:B,joinerId:B,inviteAt:old.createdAt,claimedAt:serverTimestamp(),appVersion:"4.1",protocolVersion:1,displayName:"B"},
      ["friendSeats/"+B]:{code,slot:"2",joinerId:B},[invitePath(B)+"/joined"]:true
    }));
    assert.equal(await read(b,"friendSeats/"+B),null);
  });
}
test("P2, P3 and competing P4 claims have at most one winner per seat", async()=>{
  await createProtected();
  const participants=[B,C,"d".repeat(28),"e".repeat(28)];
  const clients=participants.map(uid=>env.authenticatedContext(uid).database());
  await env.withSecurityRulesDisabled(async ctx=>{
    const admin=ctx.database();
    for(const uid of participants) {
      const edge={sender:A,recipient:uid,status:"accepted",createdAt:serverTimestamp()};
      await write(admin,{[path(A,uid)]:edge,[path(uid,A)]:edge,
        [invitePath(uid)]:{roomCode:code,instance,createdAt:serverTimestamp()}});
    }
  });
  await claimSeat(clients[0],B,2);
  await claimSeat(clients[1],C,3);
  const result=await Promise.allSettled([2,3].map(i=>claimSeat(clients[i],participants[i],4)));
  assert.equal(result.filter(x=>x.status==="fulfilled").length,1);
  const claims=await read(a,base+"/claims");
  assert.equal(claims[2].uid,B); assert.equal(claims[3].uid,C);
  assert.ok(participants.slice(2).includes(claims[4].uid));
});

const beginRecovery = async token=>write(b,{
  [base+"/claims/2"]:null, ["friendSeats/"+B]:null,
  [invitePath(B)]:{...await read(b,invitePath(B)),recoverAt:serverTimestamp(),recoverToken:token}
});
async function retryAdmission() {
  const invite = await read(b,invitePath(B));
  const joinerId=B+"new";
  return write(b,{
    [base+"/claims/2"]:{uid:B,joinerId,inviteAt:invite.createdAt,claimedAt:serverTimestamp(),
      appVersion:"4.1",protocolVersion:1,displayName:"Player 2"},
    ["friendSeats/"+B]:{code,slot:"2",joinerId},
    [invitePath(B)]:{...invite,recoverAt:null,recoverToken:null}
  });
}
test("a normal leave consumes the invitation even before its original deadline",async()=>{
  await befriend(); await createProtected(); await offerInvite(); await claimSeat(b,B,2);
  await write(b,{[base+"/claims/2"]:null,["friendSeats/"+B]:null});
  await assertFails(get(ref(b,base+"/meta")));
  await assertFails(retryAdmission());
  await assertFails(beginRecovery(B+"2"));
});
test("only a matching seat release allows one recovery and a new session token",async()=>{
  await befriend(); await createProtected(); await offerInvite(); await claimSeat(b,B,2);
  await assertFails(beginRecovery(B+"wrong"));
  await assertFails(update(ref(b,invitePath(B)),{recoverToken:B+"2",recoverAt:serverTimestamp()}));
  await beginRecovery(B+"2");
  await assertSucceeds(get(ref(b,base+"/meta")));
  await assertFails(claimSeat(b,B,2));
  await retryAdmission();
  assert.equal((await read(b,invitePath(B))).recoverAt,undefined);
  await assertFails(beginRecovery(B+"2"));
  await write(b,{[base+"/claims/2"]:null,["friendSeats/"+B]:null});
  await assertFails(retryAdmission());
});
test("an expired recovery or stale host cannot authorize a replacement",async()=>{
  await befriend(); await createProtected(); await offerInvite(); await claimSeat(b,B,2);
  await beginRecovery(B+"2");
  await env.withSecurityRulesDisabled(ctx=>set(ref(ctx.database(),base+"/live"),Date.now()-151000));
  await assertFails(retryAdmission());
  await set(ref(a,base+"/live"),serverTimestamp());
  await env.withSecurityRulesDisabled(ctx=>set(ref(ctx.database(),invitePath(B)+"/recoverAt"),Date.now()-46000));
  await assertFails(retryAdmission());
});

test("1000-link fixture keeps roster and newest alerts bounded and private",async()=>{
  const owner="friendLinks/"+A;
  const contacts={};
  for(let i=0;i<1000;i++){
    const sender=String(i).padStart(28,"b");
    contacts[sender]={sender,recipient:A,status:"pending",createdAt:1000-i,updatedAt:1000-i};
  }
  await env.withSecurityRulesDisabled(ctx=>set(ref(ctx.database(),owner),contacts));
  const latest=(db,n)=>get(query(ref(db,owner),orderByChild("updatedAt"),limitToLast(n)));
  const alerts = await latest(a,25);
  assert.equal(alerts.size,25);
  assert.equal(Math.min(...Object.values(alerts.val()).map(record=>record.updatedAt)),976);
  assert.equal((await get(query(ref(a,owner),orderByKey(),limitToFirst(26)))).size,26);
  await assertFails(latest(a,26));
  await assertFails(latest(b,25));
  await assertFails(set(ref(a,"friendPrefs/"+A),"invalid"));
});

test("a pre-release display name can gain a revision without overwriting it",async()=>{
  await env.withSecurityRulesDisabled(ctx=>set(ref(ctx.database(),"friendProfiles/"+A),{displayName:"Legacy"}));
  await update(ref(a,"friendProfiles/"+A),{revision:1,displayName:"Legacy"});
  assert.deepEqual(await read(a,"friendProfiles/"+A),{revision:1,displayName:"Legacy"});
  await assertFails(get(ref(b,"friendRequests")));
});

import {previewMigration} from "./migration.mjs";
test("offline migration preserves peers and excludes ambiguous, blocked and stale data",()=>{
  const first="player_"+A, second="user_"+B;
  const edge={sender:first,recipient:second,status:"accepted"};
  const legacy={friendProfiles:{[first]:{displayName:"A"},[second]:{displayName:"B"}},
    friendRequests:{[first+"_"+second]:edge},friendPresence:{[first]:1},friendInvites:{[first]:{[second]:{roomCode:"123456"}}}};
  const {changes,rejected}=previewMigration(legacy,1234);
  assert.deepEqual(rejected,[]);
  assert.equal(Object.keys(changes).length,4);
  assert.deepEqual(changes[path(first,second)],{...edge,createdAt:1234,updatedAt:1234});
  assert.deepEqual(changes[path(second,first)],changes[path(first,second)]);
  assert.equal(legacy.friendProfiles[first].revision,undefined);
  for (const conflict of [
    {friendBlocks:{[second]:{[first]:true}}},
    {friendLinks:{[first]:{[second]:edge}}},
    {friendRequests:{...legacy.friendRequests,[second+"_"+first]:{sender:second,recipient:first,status:"pending"}}},
    {friendRequests:{malformed:edge}}
  ]) {
    const result=previewMigration({...legacy,...conflict},1234);
    assert.equal(result.rejected.length,1);
    assert.equal(result.changes[path(first,second)],undefined);
    assert.equal(result.changes[path(second,first)],undefined);
  }
});

const admin = work => env.withSecurityRulesDisabled(ctx=>work(ctx.database()));
const adminRead = async key => { let value; await admin(async db=>{value=(await get(ref(db,key))).val()}); return value; };
async function until(label, check) {
  for (let i=0;i<100;i++) { if (await check()) return; await new Promise(r=>setTimeout(r,50)); }
  assert.fail("Timed out: "+label);
}
async function sit(db=b, joinerId=B+"2", n=2) {
  const invite=await read(db,invitePath(B));
  return set(ref(db,base+"/claims/"+n),{uid:B,joinerId,inviteAt:invite.createdAt,claimedAt:serverTimestamp(),
    appVersion:"4.1",protocolVersion:1,displayName:"Player 2"});
}
async function seatB() { await befriend(); await createProtected(); await offerInvite(); await claimSeat(b,B,2); }

test("a dropped player gets the same private seat back without a new invitation",async()=>{
  await seatB();
  await remove(ref(b,base+"/claims/2"));
  await assertFails(sit(c));
  await assertFails(sit(b,B+"other"));
  await assertFails(sit(b,B+"2",3));
  await assertSucceeds(get(ref(b,base+"/claims/2")));
  await assertSucceeds(sit());
  await assertFails(claimSeat(b,B,3));
  // Hours into a game, long after the invitation and the normal admission limit.
  await admin(db=>set(ref(db,base+"/meta/createdAt"),Date.now()-10800000));
  await remove(ref(b,base+"/claims/2"));
  await assertSucceeds(sit());
});
test("a dropped player may return with a new session token but only once per seat",async()=>{
  await seatB();
  await remove(ref(b,base+"/claims/2"));
  const invite=await read(b,invitePath(B)), joinerId=B+"new";
  const claim={uid:B,joinerId,inviteAt:invite.createdAt,claimedAt:serverTimestamp(),appVersion:"4.1",protocolVersion:1,displayName:"P"};
  await assertSucceeds(write(b,{[base+"/claims/2"]:claim,["friendSeats/"+B]:{code,slot:"2",joinerId}}));
  await assertFails(write(b,{[base+"/claims/3"]:claim,["friendSeats/"+B]:{code,slot:"3",joinerId}}));
});
for (const reason of ["left","blocked","unfriended","host offline","room closed","seat taken"]) {
  test("a private seat cannot be restored after: "+reason,async()=>{
    await seatB();
    if (reason==="left") await write(b,{[base+"/claims/2"]:null,["friendSeats/"+B]:null});
    else await remove(ref(b,base+"/claims/2"));
    const invite=await adminRead(invitePath(B));
    if (reason==="blocked") await block(a,A,B);
    if (reason==="unfriended") await unlink(a,A,B,await read(a,path(A,B)));
    if (reason==="host offline") await remove(ref(a,base+"/live"));
    if (reason==="room closed") await remove(ref(a,base));
    if (reason==="seat taken") await admin(db=>set(ref(db,base+"/claims/2"),{uid:C,joinerId:C}));
    await assertFails(set(ref(b,base+"/claims/2"),{uid:B,joinerId:B+"2",inviteAt:invite.createdAt,
      claimedAt:serverTimestamp(),appVersion:"4.1",protocolVersion:1,displayName:"P"}));
  });
}
test("a real host disconnect pauses a private room and keeps its players",async()=>{
  await seatB();
  await onDisconnect(ref(a,base+"/live")).remove();
  goOffline(a);
  try { await until("live removed",async()=>await adminRead(base+"/live")===null); }
  finally { goOnline(a); }
  const room=await adminRead(base);
  assert.equal(room.meta.host,A);
  assert.equal(room.claims[2].uid,B);
  await assertSucceeds(set(ref(a,base+"/live"),serverTimestamp()));
  await assertSucceeds(set(ref(a,base+"/slots/2/offer"),"placeholder restarted offer"));
});
test("a real guest disconnect deletes the claim even though the player comes straight back",async()=>{
  const claim="rooms/123456/claims/2";
  const drop=env.unauthenticatedContext().database();
  await set(ref(guest,"rooms/123456/status"),"waiting");
  await set(ref(drop,claim),{joinerId:"one"});
  await onDisconnect(ref(drop,claim)).remove();
  goOffline(drop); goOnline(drop);
  await until("claim removed",async()=>await adminRead(claim)===null);
  await assertSucceeds(set(ref(drop,claim),{joinerId:"one"}));
  assert.equal((await adminRead(claim)).joinerId,"one");
});
test("only an old private room without a host can be cleared by someone else",async()=>{
  await createProtected();
  await assertFails(remove(ref(c,base)));
  await admin(db=>set(ref(db,base+"/meta/createdAt"),Date.now()-7300000));
  await assertFails(remove(ref(c,base)));
  await remove(ref(a,base+"/live"));
  await assertFails(remove(ref(guest,base)));
  await assertFails(remove(ref(c,base+"/meta")));
  await assertSucceeds(remove(ref(c,base)));
});

const list = (db, id, name, extra={}) => set(ref(db,"friendDirectory/"+id),{name,key:name.toLowerCase(),...extra});
const ticket = (db, id, term) => set(ref(db,"friendSearch/"+id),{term,at:serverTimestamp()});
const find = (db, prefix, limit=10, end=prefix+"\uf8ff") =>
  get(query(ref(db,"friendDirectory"),orderByChild("key"),startAt(prefix),endAt(end),limitToFirst(limit)));
const rename = (db, id, displayName) => update(ref(db,"friendProfiles/"+id),{displayName,revision:2});

test("players are found by the start of their name, in any case",async()=>{
  await rename(b,B,"Cam Pelz"); await rename(c,C,"CAMERON");
  await assertSucceeds(list(b,B,"Cam Pelz")); await assertSucceeds(list(c,C,"CAMERON"));
  await ticket(a,A,"~cam");
  const found = await assertSucceeds(find(a,"cam"));
  const names = []; found.forEach(x=>{names.push(x.val().name)});
  assert.deepEqual(names.sort(),["CAMERON","Cam Pelz"]);
  // Finding a name is enough to send a request.
  await assertSucceeds(send(a,A,B));
});
test("the name list cannot be browsed, widened or read without a matching search",async()=>{
  await rename(b,B,"Cam Pelz"); await list(b,B,"Cam Pelz");
  await assertFails(find(a,"cam"));
  await assertFails(find(guest,"cam"));
  await ticket(a,A,"~cam");
  await assertFails(get(ref(a,"friendDirectory")));
  await assertFails(get(ref(a,"friendDirectory/"+B)));
  await assertFails(find(a,"ca"));
  await assertFails(find(a,"cam",11));
  await assertFails(find(a,"cam",10,"zzz"));
  await assertFails(ticket(a,A,"~dan"));
  await assertFails(ticket(b,B,"~c"));
  await assertFails(ticket(b,B,"~CAM"));
});
test("nobody can list another player, a false name or a false handle",async()=>{
  await rename(b,B,"Cam Pelz");
  await assertFails(list(a,B,"Cam Pelz"));
  await assertFails(list(b,B,"Someone Else"));
  await assertFails(set(ref(b,"friendDirectory/"+B),{name:"Cam Pelz",key:"admin"}));
  await assertFails(list(b,B,"Cam Pelz",{handle:"pilot"}));
  await write(b,{["friendProfiles/"+B+"/handle"]:"pilot","friendHandles/pilot":B});
  await assertSucceeds(list(b,B,"Cam Pelz",{handle:"pilot"}));
});
test("turning off requests or name search keeps a player out of the list",async()=>{
  for (const key of ["requests","search"]) {
    await set(ref(b,"friendPrefs/"+B+"/"+key),false);
    await assertFails(list(b,B,"b"));
    await assertSucceeds(remove(ref(b,"friendDirectory/"+B)));
    await set(ref(b,"friendPrefs/"+B+"/"+key),true);
  }
  await assertSucceeds(list(b,B,"b"));
});
test("a friend can be invited to an ordinary room, a stranger cannot",async()=>{
  const invite = (db,from,to,roomCode,more={}) => write(db,{
    ["friendInvites/"+to+"/"+from]:{roomCode,instance:"i".repeat(24),createdAt:serverTimestamp(),...more},
    ["friendInviteRate/"+from]:{peer:to,at:serverTimestamp()}
  });
  await set(ref(guest,"rooms/123456"),{status:"waiting"});
  await assertFails(invite(a,A,B,"123456"));
  await send(a,A,B); await accept(b,await read(b,path(B,A)));
  await assertFails(invite(a,A,B,"654321"));
  await assertFails(invite(a,A,B,"012345"));
  await assertFails(invite(a,A,C,"123456"));
  await assertFails(invite(a,A,B,"123456",{joined:true}));
  await set(ref(b,"friendPrefs/"+B+"/invites"),false);
  await assertFails(invite(a,A,B,"123456"));
  await set(ref(b,"friendPrefs/"+B+"/invites"),true);
  await assertSucceeds(invite(a,A,B,"123456"));
  await assertFails(invite(a,A,B,"123456"));
  await assertFails(get(ref(c,"friendInvites/"+B+"/"+A)));
  await assertSucceeds(remove(ref(b,"friendInvites/"+B+"/"+A)));
});
