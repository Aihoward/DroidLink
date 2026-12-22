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
const matches = ['sender','recipient','status','createdAt'].map(k=>val(reverse,k)+' === '+val('newData',k)).join(' && ');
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
  friendSearch:ticket('term',{'.validate':"newData.isString() && ("+valid("newData.val()")+" || newData.val().matches(/^@[a-z][a-z0-9_]{2,19}$/))"},6000),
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
  friendPrefs:{$uid:{'.read':self,'.write':self,
    $setting:{'.validate':"$setting.matches(/^(visible|requests|invites|quiet)$/) && newData.isBoolean()"}
  }},
  friendLinks:{$uid:{'.read':bounded,$peer:{
    '.read':self,
    '.write':ownerOrPeer+" && $uid !== $peer && (newData.exists() || !data.exists() || ("+deletion+"))",
    '.validate':[
      "newData.hasChildren(['sender','recipient','createdAt','status'])",
      valid('$uid'),valid('$peer'),endpoints,matches,profile('$uid'),profile('$peer'),
      clear('root','$uid','$peer'),clear(post,'$uid','$peer'),'(('+creation+') || ('+acceptance+'))'
    ].join(' && '),
    sender:{'.validate':'newData.isString()'},recipient:{'.validate':'newData.isString()'},
    createdAt:{'.validate':'newData.isNumber()'},status:{'.validate':'newData.isString()'},...other
  }}},
  friendBlocks:{$uid:{'.read':bounded,$peer:{
    '.read':self,
    '.write':self+" && $peer !== $uid && "+valid('$peer')+" && (!newData.exists() || ("+profile('$peer')+" && !"+pair(post,'$uid','$peer')+".exists() && !"+reverse+".exists() && "+noInvites+"))",
    '.validate':"newData.val() === true"
  }}},
  friendPresence:{$uid:{
    '.read':user+" && (auth.uid === $uid || ("+unblocked+" && "+allowed('$uid','visible')+" && "+val(link,'status')+" === 'accepted'))",
    $connection:{
      '.write':self+" && "+valid('$connection')+" && (!newData.exists() || "+profile('$uid')+")",
      '.validate':"newData.hasChildren(['state','at'])", at:stamp,
      state:{'.validate':"newData.val().matches(/^(online|busy|hosting|playing|quiet)$/)"},...other
    }
  }},
  // Legacy room codes have no authenticated host binding. Permit deletion only.
  friendInvites:{$recipient:{$sender:{
    '.write':"auth != null && (auth.uid === $sender || auth.uid === $recipient) && !newData.exists()"
  }}}
};
if (process.argv[1] && import.meta.url===pathToFileURL(process.argv[1]).href)
  writeFileSync(new URL("../../database.rules.json",import.meta.url), JSON.stringify({rules},null,2)+"\n");
