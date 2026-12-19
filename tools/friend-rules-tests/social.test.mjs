import { readFile } from "node:fs/promises";
import { before, after, test } from "node:test";
import { initializeTestEnvironment, assertFails, assertSucceeds } from "@firebase/rules-unit-testing";
import { ref, set, get, update, remove, query, orderByChild, equalTo, serverTimestamp } from "firebase/database";

const A = "a".repeat(28), B = "b".repeat(28), C = "c".repeat(28);
const key = (sender, recipient) => sender + "_" + recipient;
let env, a, b, c, unauth;
before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-droidlink",
    database: { rules: await readFile(new URL("../../database.rules.json", import.meta.url), "utf8") }
  });
  a = env.authenticatedContext(A).database();
  b = env.authenticatedContext(B).database();
  c = env.authenticatedContext(C).database();
  unauth = env.unauthenticatedContext().database();
});
after(async () => { await env?.cleanup(); });

test("friend permissions, acceptance, presence, invites, blocking and room-code compatibility", async () => {
  for (const [db, uid] of [[a,A],[b,B],[c,C]]) {
    await assertSucceeds(set(ref(db, "friendProfiles/"+uid), {displayName: uid[0]}));
  }
  await assertFails(set(ref(a,"friendProfiles/"+B), {displayName:"spoof"}));
  await assertFails(get(ref(unauth, "friendProfiles/"+A)));
  await assertFails(get(ref(a,"friendProfiles")));
  await assertSucceeds(get(ref(a,"friendProfiles/"+B)));
  const edge = "friendRequests/"+key(A,B);
  await assertFails(set(ref(c,edge), {sender:A,recipient:B,status:"pending"}));
  await assertFails(set(ref(a,edge), {sender:A,recipient:B,status:"accepted"}));
  await assertSucceeds(set(ref(a,edge), {sender:A,recipient:B,status:"pending"}));
  await assertFails(set(ref(b,"friendRequests/"+key(B,A)), {sender:B,recipient:A,status:"pending"}));
  await assertSucceeds(get(query(ref(b,"friendRequests"),orderByChild("recipient"),equalTo(B))));
  await assertFails(get(ref(c,edge)));
  await assertFails(get(ref(b,"friendRequests")));
  await assertFails(update(ref(a,edge),{status:"accepted"}));
  await assertFails(update(ref(c,edge),{status:"accepted"}));
  await assertSucceeds(update(ref(b,edge),{status:"accepted"}));
  await assertSucceeds(set(ref(b,"friendPresence/"+B),serverTimestamp()));
  await assertSucceeds(get(ref(a,"friendPresence/"+B)));
  await assertFails(get(ref(c,"friendPresence/"+B)));
  await assertSucceeds(set(ref(unauth,"rooms/123456"),{status:"waiting"}));
  const invite="friendInvites/"+B+"/"+A;
  await assertSucceeds(set(ref(a,invite),{roomCode:"123456", createdAt:serverTimestamp()}));
  await assertFails(set(ref(a,invite),{roomCode:"123456", createdAt:serverTimestamp()}));
  await assertSucceeds(get(ref(b,"friendInvites/"+B)));
  await assertFails(get(ref(c,invite)));
  await assertSucceeds(remove(ref(b,invite)));
  await assertSucceeds(set(ref(b,"friendBlocks/"+B+"/"+A),true));
  await assertFails(get(ref(a,"friendPresence/"+B)));
  await assertFails(set(ref(a,invite),{roomCode:"123456", createdAt:serverTimestamp()}));
  await assertSucceeds(remove(ref(b,edge)));
  await assertFails(set(ref(a,edge),{sender:A,recipient:B,status:"pending"}));
  await assertSucceeds(remove(ref(b,"friendBlocks/"+B+"/"+A)));
  await assertSucceeds(set(ref(a,edge),{sender:A,recipient:B,status:"pending"}));
  await assertSucceeds(remove(ref(a,edge)));
  await assertSucceeds(remove(ref(unauth,"rooms/123456")));
});
