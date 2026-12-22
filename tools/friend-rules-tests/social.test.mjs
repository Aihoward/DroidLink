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
    ["friendSends/"+from]:{peer:to, at:serverTimestamp()}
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
    projectId:"demo-droidlink",
    database:{rules:await readFile(new URL("../../database.rules.json", import.meta.url), "utf8")}
  });
  [a,b,c]=[A,B,C].map(id=>env.authenticatedContext(id).database());
  guest=env.unauthenticatedContext().database();
});
beforeEach(async () => {
  await env.clearDatabase();
  for (const [db,id] of [[a,A],[b,B],[c,C]]) {
    await set(ref(db,"friendProfiles/"+id),{displayName:id[0]});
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
