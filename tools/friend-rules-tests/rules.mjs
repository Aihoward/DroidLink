// Build the checked-in RTDB rules with node tools/friend-rules-tests/rules.mjs.
// The emulator suite checks drift. No runtime or server deployment is needed.
import { writeFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const valid = x => x+".matches(/^[A-Za-z0-9_-]{20,128}$/)";
const handle = x => x+".matches(/^[a-z][a-z0-9_]{2,19}$/)";
const self = 'auth != null && auth.uid === $uid';
const user = 'auth != null && '+valid('auth.uid');
const other = {$other:{'.validate':false}};
const after = depth => "newData"+".parent()".repeat(depth);
const get = (db,...parts) => parts.reduce((v,k)=>v+'.child('+k+')',db);
const at = (db,name,...keys)=>get(db,"'"+name+"'",...keys);
const val = (x,k)=>at(x,k)+".val()";
const pair = (db,u,v)=>at(db,'friendLinks',u,v);
const clear = (db,u,v)=>'!'+at(db,'friendBlocks',u,v)+'.exists() && !'+at(db,'friendBlocks',v,u)+'.exists()';
const allowed = (uid,k)=>val(at('root','friendPrefs',uid),k)+' !== false';
const profile = uid=>at('root','friendProfiles',uid)+'.exists()';
const search = at('root','friendSearch','auth.uid');
const link = pair('root','auth.uid','$uid');
const unblocked = clear('root','auth.uid','$uid');
const canFind = uid=>profile('auth.uid')+' && '+clear('root','auth.uid',uid)+' && '+allowed(uid,'requests');
const grant = term=>val(search,'at')+' > now - 15000 && '+val(search,'term')+' === '+term;
const ownerOrPeer = "auth != null && ($uid === auth.uid || $peer === auth.uid)";
const ownOrPeerId = "($uid === auth.uid ? $peer : $uid)";
const post = after(3);
const reverse = pair(post,'$peer','$uid');
const matches = ['sender','recipient','status','createdAt','updatedAt'].map(k=>val(reverse,k)+' === '+val('newData',k)).join(' && ');
const sender = val('newData','sender'), recipient = val('newData','recipient');
const endpoints = '(('+sender+' === $uid && '+recipient+' === $peer) || ('+sender+' === $peer && '+recipient+' === $uid))';
const sends = at(post,'friendSends','auth.uid');
const creation = [
  '!data.exists()', sender+' === auth.uid', val('newData','status')+" === 'pending'",
  val('newData','createdAt')+' === now', allowed(recipient,'requests'),
  val(sends,'peer')+' === '+recipient, val(sends,'at')+' === now',
  "(!root.child('friendSends').child(auth.uid).exists() || root.child('friendSends').child(auth.uid).child('at').val() <= now - 60000)"
].join(' && ');
const acceptance = [
  "data.child('status').val() === 'pending'", "newData.child('status').val() === 'accepted'",
  recipient+' === auth.uid', ...['sender','recipient','createdAt'].map(k=>val('data',k)+' === '+val('newData',k))
].join(' && ');
const guard = at(post,'friendRemovals','auth.uid');
const removal = [val(guard,'at')+' === now',val(guard,'peer')+' === '+ownOrPeerId,
  val(guard,'createdAt')+" === data.child('createdAt').val()",val(guard,'status')+" === data.child('status').val()"].join(" && ");
const noInvite = (u,v)=>"!"+at(post,'friendInvites',u,v)+".exists()";
const noInvites = noInvite('$uid','$peer')+' && '+noInvite('$peer','$uid');
const deletion = "!"+reverse+".exists() && "+noInvites+" && ("+at(post,'friendBlocks','auth.uid',ownOrPeerId)+".val() === true || ("+removal+"))";
const bounded = self+' && query.orderByKey && query.limitToFirst != null && query.limitToFirst <= 26';
const stamp = {'.validate':'newData.val() === now'};
const peer = {'.validate':valid('newData.val()')+" && newData.val() !== auth.uid"};
function ticket(field, validation, ms) {
  return {$uid:{
    '.write':self+" && newData.exists() && "+profile('$uid')+" && (!data.exists() || data.child('at').val() <= now - "+ms+")",
    '.validate':"newData.hasChildren(['"+field+"','at'])", [field]:validation, at:stamp,...other
  }};
}
export const rules = {
  '.read':false,'.write':false,
  rooms:{$room:{'.read':"$room.matches(/^[0-9]{6}$/)",'.write':"$room.matches(/^[0-9]{6}$/)"}},
  friendProfiles:{$uid:{
    '.read':user+' && (auth.uid === $uid || ('+unblocked+' && ('+link+'.exists() || ('+allowed('$uid','requests')+' && ('+grant('$uid')+' || ('+grant("('@' + data.child('handle').val())")+" && data.child('handle').exists()))))))",
    '.write':self+' && '+valid('$uid')+' && newData.exists()',
    '.validate':"newData.hasChildren(['displayName','revision']) && (!data.child('handle').exists() || data.child('handle').val() === newData.child('handle').val())",
    displayName:{'.validate':"newData.isString() && newData.val().length > 0 && newData.val().length <= 24 && (!data.exists() || data.val() === newData.val() || !data.parent().child('revision').exists() || newData.parent().child('revision').val() === data.parent().child('revision').val() + 1)"},
    revision:{'.validate':"newData.isNumber() && ((!data.exists() && newData.val() === 1) || (data.exists() && (newData.val() === data.val() + 1 || newData.val() === data.val())))"},
    handle:{'.validate':handle('newData.val()')+" && "+at(post,'friendHandles','newData.val()')+".val() === $uid"},
    ...other
  }},
  friendHandles:{$name:{
    '.read':user+' && '+grant("('@' + $name)")+' && data.exists() && '+canFind('data.val()'),
    '.write':user+' && !data.exists() && newData.val() === auth.uid && '+handle('$name')+' && '+val(at(after(2),'friendProfiles','auth.uid'),'handle')+' === $name'
  }},
  friendSearch:ticket('term',{'.validate':"newData.isString() && ("+valid("newData.val()")+" || newData.val().matches(/^@[a-z][a-z0-9_]{2,19}$/) || (newData.val().matches(/^~.{2,24}$/) && newData.val() === newData.val().toLowerCase()))"},6000),
  // Search by name. Players list themselves, and turning off friend requests or name search removes the entry.
  // A read must match the caller's own fresh search ticket, so the list cannot be browsed or copied quickly.
  friendDirectory:{
    '.indexOn':['key'],
    '.read':user+" && query.orderByChild === 'key' && query.limitToFirst != null && query.limitToFirst <= 10 && query.startAt != null && query.endAt === query.startAt + '\uf8ff' && "+grant("('~' + query.startAt)"),
    $uid:{
      '.read':self,
      '.write':self+" && (!newData.exists() || ("+profile('$uid')+" && "+allowed('$uid','requests')+" && "+allowed('$uid','search')+"))",
      '.validate':"newData.hasChildren(['key','name'])",
      name:{'.validate':"newData.val() === "+val(at(post,'friendProfiles','$uid'),'displayName')},
      key:{'.validate':"newData.isString() && newData.val() === newData.parent().child('name').val().toLowerCase()"},
      handle:{'.validate':"newData.isString() && newData.val() === "+val(at(post,'friendProfiles','$uid'),'handle')},
      ...other
    }
  },
  friendSends:{$uid:{
    '.read':self,
    '.write':self+" && newData.exists() && "+profile('$uid')+" && (!data.exists() || data.child('at').val() <= now - 60000)",
    '.validate':"newData.hasChildren(['peer','at','count','since']) && newData.child('count').val() <= 20 && ((!data.exists() || data.child('since').val() <= now - 86400000) ? (newData.child('count').val() === 1 && newData.child('since').val() === now) : (newData.child('count').val() === data.child('count').val() + 1 && newData.child('since').val() === data.child('since').val()))",
    at:stamp,peer,count:{'.validate':'newData.isNumber()'},since:{'.validate':'newData.isNumber()'},...other
  }},
  friendRemovals:{$uid:{
    '.write':self+' && newData.exists()',
    '.validate':"newData.hasChildren(['peer','at','createdAt','status'])",
    at:stamp,peer,createdAt:{'.validate':"newData.isNumber()"},
    status:{'.validate':"newData.val() === 'pending' || newData.val() === 'accepted'"},...other
  }},
  friendPrefs:{$uid:{'.read':self,'.write':self,'.validate':'newData.hasChildren()',
    $setting:{'.validate':"$setting.matches(/^(visible|requests|search|invites|quiet|requestAlerts|acceptAlerts|inviteAlerts)$/) && newData.isBoolean()"}
  }},
  friendLinks:{$uid:{
    '.indexOn':['updatedAt'],
    '.read':"("+bounded+") || ("+self+" && query.orderByChild === 'updatedAt' && query.limitToLast != null && query.limitToLast <= 25)",
    $peer:{
    '.read':self,
    '.write':ownerOrPeer+" && $uid !== $peer && (newData.exists() || !data.exists() || ("+deletion+"))",
    '.validate':[
      "newData.hasChildren(['sender','recipient','createdAt','status','updatedAt']) && newData.child('updatedAt').val() === now",
      valid('$uid'),valid('$peer'),endpoints,matches,profile('$uid'),profile('$peer'),
      clear('root','$uid','$peer'),clear(post,'$uid','$peer'),'(('+creation+') || ('+acceptance+'))'
    ].join(' && '),
    sender:{'.validate':'newData.isString()'},recipient:{'.validate':'newData.isString()'},
    createdAt:{'.validate':'newData.isNumber()'},updatedAt:stamp,status:{'.validate':'newData.isString()'},...other
  }}},
  friendBlocks:{$uid:{'.read':bounded,$peer:{
    '.read':self,
    '.write':self+" && $peer !== $uid && "+valid('$peer')+" && (!newData.exists() || ("+profile('$peer')+" && !"+pair(post,'$uid','$peer')+".exists() && !"+reverse+".exists() && "+noInvites+"))",
    '.validate':"newData.val() === true"
  }}},
  friendPresence:{$uid:{
    '.indexOn':['at'],
    '.read':user+" && query.orderByChild === 'at' && query.limitToLast != null && query.limitToLast <= 5 && (auth.uid === $uid || ("+unblocked+" && "+allowed('$uid','visible')+" && "+val(link,'status')+" === 'accepted'))",
    $connection:{
      '.write':self+" && "+valid('$connection')+" && (!newData.exists() || "+profile('$uid')+")",
      '.validate':"newData.hasChildren(['state','at'])", at:stamp,
      state:{'.validate':"newData.val().matches(/^(online|busy|hosting|playing|quiet)$/)"},...other
    }
  }},
};

// The public rules under rooms grant access at the parent. Use the same signaling shape at
// a closed sibling root so legacy guests never acquire access to protected signaling.
const room = at("root","friendRooms","$code");
const meta = at(room,"meta");
const owner = val(meta,"host");
const host = user+" && "+owner+" === auth.uid";
const slot = "$slot.matches(/^[234]$/)";
const claim = at(room,"claims","$slot");
const member = user+" && "+val(claim,"uid")+" === auth.uid";
const invited = at("root","friendInvites","auth.uid",owner);
const linked = (a,b)=>val(pair("root",a,b),"status")+" === 'accepted' && "+clear("root",a,b);
const prefs = uid => allowed(uid,"invites")+" && "+val(at("root","friendPrefs",uid),"quiet")+" !== true";
const hasAccess = [
  user,at(meta,"host")+".isString()",linked("auth.uid",owner),
  val(invited,"roomCode")+" === $code", val(invited,"instance")+" === "+val(meta,"instance"),
  val(meta,"createdAt")+" > now - 7200000", val(room,"live")+" > now - 150000",
  // Comparing a missing value is an error that denies the whole rule, including later alternatives.
  "("+val(invited,"joined")+" === true ? ("+at(invited,"recoverAt")+".exists() && "+val(invited,"recoverAt")+" > now - 45000) : ("+val(invited,"createdAt")+" > now - 120000 && "+prefs("auth.uid")+"))"
].join(" && ");
// A seat pointer can only be written together with a real claim, and leaving deletes it. After a
// dropped connection the claim is gone but the pointer remains, so that player may sit down again.
const seat = at("root","friendSeats","auth.uid");
const seated = [
  user,at(meta,"host")+".isString()",linked("auth.uid",owner),val(seat,"code")+" === $code",
  val(invited,"joined")+" === true",val(invited,"roomCode")+" === $code",
  val(invited,"instance")+" === "+val(meta,"instance"),val(room,"live")+" > now - 150000"
].join(" && ");
// Any signed-in user may clear a room that is past its two-hour admission limit and has no live host.
const abandoned = user+" && "+val(meta,"createdAt")+" <= now - 7200000 && (!"+at(room,"live")+".exists() || "+val(room,"live")+" <= now - 150000)";
const reader = "("+host+") || ("+hasAccess+") || ("+seated+")";
const nextSeat = at(after(4),"friendSeats","auth.uid");
const nextInvite = at(after(4),"friendInvites","auth.uid",owner);
const slotOwner = "("+host+") || ("+member+")";
const playerField = {'.validate':'newData.isString() && newData.val().length >= 1 && newData.val().length <= 24'};
const identifier = {'.validate':valid('newData.val()')};
const codeField = {'.validate':"newData.val().matches(/^0[0-9]{5}$/)"};
const desc = {'.validate':"newData.isString() && newData.val().length >= 16 && newData.val().length <= 262144"};
const candidate = {
  '.validate':"newData.hasChildren(['candidate','sdpMLineIndex','createdAt'])",
  candidate:{'.validate':"newData.isString() && newData.val().length <= 4096"},
  sdpMid:{'.validate':"newData.isString() && newData.val().length <= 64"},
  sdpMLineIndex:{'.validate':"newData.isNumber() && newData.val() >= 0 && newData.val() <= 16"},
  createdAt:stamp,...other
};
rules.friendRooms = {$code:{
  '.write':"!newData.exists() && (("+host+") || ("+abandoned+"))",
  meta:{
    '.read':reader,
    '.write':user+" && $code.matches(/^0[0-9]{5}$/) && !data.parent().exists() && newData.child('host').val() === auth.uid && "+profile("auth.uid"),
    '.validate':"newData.hasChildren(['host','instance','createdAt','appVersion','protocolVersion'])",
    host:identifier,instance:identifier,createdAt:stamp,
    appVersion:{'.validate':"newData.val().matches(/^[A-Za-z0-9._+-]{1,32}$/)"},
    protocolVersion:{'.validate':"newData.isNumber() && newData.val() >= 1 && newData.val() <= 1000"},...other
  },
  live:{'.write':host,...stamp},
  claims:{
    '.read':reader,
    $slot:{
      '.read':member,
      '.write':slot+" && ((("+member+") && !newData.exists()) || (!data.exists() && newData.exists() && (("+hasAccess+") || ("+seated+"))))",
      '.validate':[
        "newData.hasChildren(['uid','joinerId','claimedAt','displayName','appVersion','protocolVersion','inviteAt'])",
        "newData.child('uid').val() === auth.uid",val('newData','appVersion')+" === "+val(meta,'appVersion'),
        val('newData','protocolVersion')+" === "+val(meta,'protocolVersion'),
        val('newData','inviteAt')+" === "+val(invited,'createdAt'),
        val(nextSeat,'code')+" === $code",val(nextSeat,'slot')+" === $slot",
        val(nextSeat,'joinerId')+" === newData.child('joinerId').val()",
        "!"+at(nextInvite,'recoverAt')+".exists()", "!"+at(nextInvite,'recoverToken')+".exists()",
        val(nextInvite,'joined')+" === true",val(nextInvite,'createdAt')+" === "+val(invited,'createdAt'),
        at(at(room,'slots','$slot'),'offer')+".exists()"
      ].join(" && "),
      uid:identifier,joinerId:identifier,displayName:playerField,claimedAt:stamp,
      appVersion:{'.validate':'newData.isString()'},protocolVersion:{'.validate':'newData.isNumber()'},
      inviteAt:{'.validate':'newData.isNumber()'},...other
    }
  },
  slots:{$slot:{
    '.read':slot+" && ("+slotOwner+")",
    '.write':slot+" && "+host+" && !newData.exists()",
    offer:{'.write':slot+" && "+host,...desc},
    answer:{'.write':slot+" && "+member+" && newData.exists()",...desc},
    hostCandidates:{$id:{'.write':slot+" && "+host+" && !data.exists()",...candidate}},
    clientCandidates:{$id:{'.write':slot+" && "+member+" && !data.exists()",...candidate}}
  }}
}};
const seatClaim = (db,s)=>at(at(db,'friendRooms',val(s,'code')),'claims',val(s,'slot'));
rules.friendSeats = {$uid:{
  '.read':self,
  '.write':self+" && (!data.exists() || !"+seatClaim('root','data')+".exists() || "+val(seatClaim('root','data'),'joinerId')+" !== data.child('joinerId').val() || (!newData.exists() && !"+seatClaim(after(2),'data')+".exists()))",
  '.validate':"newData.hasChildren(['code','slot','joinerId']) && "+val(seatClaim(after(2),'newData'),'uid')+" === auth.uid && "+val(seatClaim(after(2),'newData'),'joinerId')+" === newData.child('joinerId').val()",
  code:codeField,slot:{'.validate':"newData.val().matches(/^[234]$/)"},joinerId:identifier,...other
}};
const inviteRoom = at("root","friendRooms",val("newData","roomCode"));
const inviteMeta = at(inviteRoom,"meta");
const rate = at(post,'friendInviteRate','$sender');
const registeredSeat = at(post,'friendSeats','$recipient');
const canSend = [
  'auth.uid === $sender', '$sender !== $recipient', linked('$sender','$recipient'),prefs('$recipient'),
  val(inviteMeta,'host')+' === auth.uid',val(inviteMeta,'instance')+" === newData.child('instance').val()",
  val(inviteRoom,'live')+" > now - 150000",val(inviteMeta,'createdAt')+" > now - 7200000",val('newData','createdAt')+" === now",
  "!newData.child('joined').exists()", "!newData.child('recoverAt').exists()", "!newData.child('recoverToken').exists()",
  "(!data.exists() || data.child('instance').val() !== newData.child('instance').val() || data.child('createdAt').val() <= now - 120000)",
  val(rate,'at')+" === now",val(rate,'peer')+" === $recipient",
  "(!root.child('friendInviteRate').child(auth.uid).exists() || root.child('friendInviteRate').child(auth.uid).child('at').val() <= now - 6000)",
  "("+[2,3,4].map(s=>"("+inviteRoom+".child('slots/"+s+"/offer').exists() && !"+inviteRoom+".child('claims/"+s+"').exists())").join(" || ")+")"
].join(" && ");
// Ordinary rooms have no owner on record, so this only proves that the room exists. The recipient is always an
// accepted friend, and joining still uses the normal room-code checks.
const canSendOpen = [
  'auth.uid === $sender', val('newData','roomCode')+".matches(/^[1-9][0-9]{5}$/)", '$sender !== $recipient',
  linked('$sender','$recipient'),prefs('$recipient'),
  at('root','rooms',val('newData','roomCode'))+'.exists()', val('newData','createdAt')+" === now",
  "!newData.child('joined').exists()", "!newData.child('recoverAt').exists()", "!newData.child('recoverToken').exists()",
  "(!data.exists() || data.child('roomCode').val() !== newData.child('roomCode').val() || data.child('createdAt').val() <= now - 120000)",
  val(rate,'at')+" === now",val(rate,'peer')+" === $recipient",
  "(!root.child('friendInviteRate').child(auth.uid).exists() || root.child('friendInviteRate').child(auth.uid).child('at').val() <= now - 6000)"
].join(" && ");
const identity = ['roomCode','instance','createdAt'].map(k=>val('newData',k)+' === '+val('data',k));
const priorSeat = at("root","friendSeats","$recipient");
const priorClaim = seatClaim("root",priorSeat);
const permitRecovery = [
  "auth.uid === $recipient",...identity, "data.child('joined').val() === true", "newData.child('joined').val() === true",
  "!data.child('recoverAt').exists()", "newData.child('recoverAt').val() === now",
  val(priorSeat,'code')+" === data.child('roomCode').val()",val(priorClaim,'uid')+" === auth.uid",
  val(priorClaim,'joinerId')+" === newData.child('recoverToken').val()",
  val(priorClaim,'inviteAt')+" === data.child('createdAt').val()",
  "!"+seatClaim(post,priorSeat)+".exists()"
].join(" && ");
const markJoined = [
  'auth.uid === $recipient',"newData.child('joined').val() === true",...identity,
  "(!data.child('joined').exists() || (data.child('recoverAt').exists() && data.child('recoverAt').val() > now - 45000))",
  "!newData.child('recoverAt').exists()", "!newData.child('recoverToken').exists()",
  val(registeredSeat,'code')+" === data.child('roomCode').val()",
  val(seatClaim(post,registeredSeat),'uid')+' === auth.uid',
  val(seatClaim(post,registeredSeat),'inviteAt')+" === data.child('createdAt').val()"
].join(" && ");
rules.friendInviteRate = ticket('peer',peer,6000);
rules.friendInvites = {$recipient:{
  '.indexOn':['createdAt'],
  '.read':"auth != null && auth.uid === $recipient && query.orderByChild === 'createdAt' && query.limitToLast != null && query.limitToLast <= 25",
  $sender:{
    '.read':"auth != null && (auth.uid === $sender || auth.uid === $recipient)",
    '.write':"auth != null && (( !newData.exists() && (auth.uid === $sender || auth.uid === $recipient)) || ("+canSend+") || ("+canSendOpen+") || ("+markJoined+") || ("+permitRecovery+"))",
    '.validate':"newData.hasChildren(['roomCode','instance','createdAt'])",
    roomCode:{'.validate':"newData.val().matches(/^[0-9]{6}$/)"},instance:identifier,createdAt:{'.validate':'newData.isNumber()'},joined:{'.validate':'newData.val() === true'},recoverAt:stamp,recoverToken:identifier,...other
  }
}};
if (process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href)
  writeFileSync(new URL("../../database.rules.json",import.meta.url), JSON.stringify({rules},null,2)+"\n");
