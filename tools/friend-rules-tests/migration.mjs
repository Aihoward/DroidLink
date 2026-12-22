// Offline review of the old PR shape only. No database client, deployment or live input.
// The old graph has no reliable creation dates. A synthetic import time must be supplied.
export function previewMigration(snapshot, importTime) {
  if (!Number.isSafeInteger(importTime) || importTime < 1) throw new Error("Invalid import time");
  const valid = id => typeof id === "string" && /^[A-Za-z0-9_-]{20,128}$/.test(id);
  const profiles = snapshot.friendProfiles ?? {};
  const blocks = snapshot.friendBlocks ?? {};
  const existing = snapshot.friendLinks ?? {};
  const groups = new Map();
  const rejected = [];
  const changes = {};
  const validProfile = id => {
    const name = profiles[id]?.displayName;
    return valid(id) && typeof name === "string" && name.trim() && name.length <= 24 && !/[\x00-\x1f\x7f]/.test(name);
  };
  for (const id of Object.keys(profiles)) {
    if (!validProfile(id)) rejected.push({key:id,reason:"invalid profile"});
    else if (profiles[id].revision === undefined) changes["friendProfiles/"+id+"/revision"] = 1;
  }
  for (const [key, record] of Object.entries(snapshot.friendRequests ?? {})) {
    const {sender:a,recipient:b,status} = record ?? {};
    // IDs may themselves contain underscores. Never split a legacy key.
    if (!validProfile(a) || !validProfile(b) || a === b || key !== a+"_"+b ||
        !["accepted","pending"].includes(status)) {
      rejected.push({key,reason:"invalid edge"});
      continue;
    }
    const pair = [a,b].sort().join(":");
    const entries = groups.get(pair) ?? [];
    entries.push({a,b,status,key});
    groups.set(pair,entries);
  }
  for (const entries of groups.values()) {
    const {a,b,status,key} = entries[0];
    if (blocks[a]?.[b] || blocks[b]?.[a] || existing[a]?.[b] || existing[b]?.[a] || entries.length !== 1) {
      rejected.push({key,reason:"blocked, existing or ambiguous"});
      continue;
    }
    const edge = {sender:a, recipient:b, status, createdAt:importTime, updatedAt:importTime};
    changes["friendLinks/"+a+"/"+b] = edge;
    changes["friendLinks/"+b+"/"+a] = {...edge};
  }
  // Old invitations and timestamps never carry authority into the new graph.
  return {changes,rejected};
}
