// Run only against an isolated preview and its private local code mailbox.
import assert from 'node:assert/strict';
import {randomBytes,randomInt} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {join} from 'node:path';
const dir=process.env.FINCORE_LOCAL_MAILBOX;
assert.ok(dir,'Set FINCORE_LOCAL_MAILBOX to the private preview directory');
const origin=process.env.TEST_ORIGIN||'http://localhost:3000';
assert.ok(['http://localhost:3000','http://127.0.0.1:3000'].includes(origin));
const email=randomBytes(10).toString('hex')+'@example.com', phone='9'+randomInt(100000000,999999999),password=randomBytes(20).toString('hex');
async function post(fields,status=200,session=false){
 const r=await fetch(origin+'/api/auth/flow',{method:'POST',headers:{origin,'Content-Type':'application/json'},body:JSON.stringify(fields)});
 const body=await r.json();
 assert.equal(r.status,status,fields.action+' '+r.status+' '+body.message);
 assert.equal(r.headers.has('set-cookie'),session);
 assert.equal(body.accessToken,undefined);
 return body;
}
const code=s=>readFileSync(join(dir,s.flow+'-'+s.stage+'.txt'),'utf8').match(/code is (\d{6})\./)[1];
const verify=s=>({action:'verify',flow:s.flow,code:code(s)});
await post({action:'signup',identifier:'12345'},400);
const a=await post({action:'signup',identifier:phone});
assert.equal(a.stage,'phone');
await post({action:'email',email,flow:a.flow},400);
await post({...verify(a),code:code(a)==='000000'?'111111':'000000'},400);
await post({action:'resend',flow:a.flow},429);
const b=await post(verify(a));
assert.equal(b.stage,'address');
await post(verify(a),410);
const c=await post({action:'email',email,flow:b.flow});
assert.equal(c.channel,'email');
await post({action:'create',password,flow:c.flow},400);
const d=await post(verify(c));
assert.equal(d.stage,'password');
const create={action:'create',password,flow:d.flow};
assert.equal((await post(create)).stage,'created');
await post(create,410);
await post({action:'login',identifier:email,password:'incorrect'},401);
for(const identifier of [email,phone]){
 const login=await post({action:'login',identifier,password});
 assert.equal(login.channel,identifier===email?'email':'SMS');
 assert.equal(login.destination,undefined);
 const message=readFileSync(join(dir,login.flow+'-login.txt'),'utf8');
 assert.ok(message.startsWith((identifier===email?email:'+91'+phone)+'\n'));
 assert.equal((await post(verify(login),200,true)).destination,'/dashboard');
 await post(verify(login),410);
}
const blocked=await post({action:'signup',identifier:'8'+phone.slice(1)});
for(let i=0;i<5;i++)await post({...verify(blocked),code:code(blocked)==='000000'?'111111':'000000'},400);
await post(verify(blocked),410);
for(const op of ['login','register']){
 const r=await fetch(origin+'/api/auth/'+op,{method:'POST',headers:{origin,'Content-Type':'application/json'},body:JSON.stringify({email,password})});
 assert.equal(r.status,410);
 const api=await fetch('http://127.0.0.1:8080/api/auth/'+op,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email,password})});
 assert.ok(!api.ok);
}
console.log('PASS signup order, wrong code, cooldown, attempt limit, replay, email and phone sign-in, removed password-only routes');
