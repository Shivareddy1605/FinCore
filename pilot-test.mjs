// For an empty disposable database and local mailbox only. Never run against a public server.
import {readFileSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import assert from 'node:assert/strict';
const dir=process.env.FINCORE_LOCAL_MAILBOX;
assert(dir && process.env.FINCORE_PILOT_LIMIT==='100' && process.env.TEST_EMPTY_DATABASE==='yes');
const url='http://127.0.0.1:8080/api/';
const password=randomBytes(18).toString('hex');
async function send(i,action,args={},check=true){
 const r=await fetch(url+'auth/flow',{method:'POST',headers:{'Content-Type':'application/json','X-FinCore-Client':'192.0.2.'+(i+1)},body:JSON.stringify({action,...args})});
 if(!check)return r.status;
 assert.equal(r.status,200,action+' '+i+' '+r.status);return r.json();
}
function verify(i,s){
 const code=readFileSync(dir+'/'+s.flow+'-'+s.stage+'.txt','utf8').match(/code is (\d{6})/)[1];
 return send(i,'verify',{flow:s.flow,code});
}
const cases=Array.from({length:101},(_,i)=>({i,identifier:String(7000000000+i),email:'pilot'+i+'@example.com'}));
for(let k=0;k<101;k+=10)await Promise.all(cases.slice(k,k+10).map(async a=>{
 const {i,identifier,email}=a;
 const b=await verify(i,await send(i,'signup',{identifier}));
 const d=await verify(i,await send(i,'email',{flow:b.flow,email}));
 assert.equal(d.stage,'password');a.flow=d.flow;
}));
console.log('101 signup challenges verified');
await Promise.all(cases.map(async a=>a.status=await send(a.i,'create',{flow:a.flow,password},false)));
console.log(Object.fromEntries([...new Set(cases.map(a=>a.status))].map(s=>[s,cases.filter(a=>a.status===s).length])));
const ok=cases.filter(a=>a.status===200);
assert.equal(ok.length,100);assert.equal(cases.filter(a=>a.status===423).length,1);
assert.equal(await send(150,'signup',{identifier:'7999999999'},false),423);
for(const a of ok.slice(0,2)){
 const u=await verify(a.i,await send(a.i,'login',{identifier:a.i===ok[0].i?a.email:a.identifier,password}));
 assert.equal(u.email,a.email);a.headers={Authorization:'Bearer '+u.accessToken,'Content-Type':'application/json'};
 const r=await fetch(url+'customers',{method:'POST',headers:a.headers,body:JSON.stringify({email:a.email,fullName:'Pilot Borrower',phoneNumber:a.identifier})});
 assert(r.ok,'profile '+r.status);a.customer=await r.json();
}
const other=await fetch(url+'customers/'+ok[0].customer.id,{headers:ok[1].headers});
assert([403,404].includes(other.status),'isolation '+other.status);
console.log('PASS admission cap, both login channels, cross-account denial');
