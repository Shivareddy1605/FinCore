// For an empty disposable database and local mailbox only. Never run against a public server.
import {readFileSync} from 'node:fs';
import {randomBytes} from 'node:crypto';
import assert from 'node:assert/strict';
const dir=process.env.FINCORE_LOCAL_MAILBOX;
assert(dir && process.env.FINCORE_PILOT_LIMIT==='100' && process.env.TEST_EMPTY_DATABASE==='yes');
const url='http://127.0.0.1:8085/api/';
const boot=await fetch(url+'v1/auth/bootstrap');
assert.equal(boot.status,200);
assert.match(boot.headers.get('x-correlation-id'),/^[a-f0-9-]{36}$/);
assert.match(boot.headers.get('cache-control'),/no-store/);
assert.deepEqual(await boot.json(),{contract:1,environment:'LOCAL_DEMO',smsConfigured:true,emailConfigured:true,identityEvidence:'UNAVAILABLE',moneyMovement:'SIMULATED_ONLY'});
const denied=await fetch(url+'account/profile');
assert.equal(denied.status,401);
assert.notEqual(denied.headers.get('x-correlation-id'),boot.headers.get('x-correlation-id'));
console.log('PASS bootstrap, correlation, auth boundary');
const password=randomBytes(18).toString('hex');
async function send(i,action,args={},check=true){
 const r=await fetch(url+'v1/auth/flow',{method:'POST',headers:{'Content-Type':'application/json','X-FinCore-Client':'192.0.2.'+(i+1)},body:JSON.stringify({action,...args})});
 if(!check)return r.status;
 assert.equal(r.status,200,action+' '+i+' '+r.status);return r.json();
}
function verify(i,s){
 const code=readFileSync(dir+'/'+s.flow+'-'+s.stage+'.txt','utf8').match(/code is (\d{6})/)[1];
 return send(i,'verify',{flow:s.flow,code});
}
import {execFileSync} from 'node:child_process';
const api=async(i,staff)=>{
 const identifier=String(7000000000+i),email='app'+i+'@example.com';
 const first=await send(i,'signup',{identifier});
 assert.equal(await send(i,'resend',{flow:first.flow},false),429);
 const b=await verify(i,first);
 assert.equal(await send(i,'verify',{flow:first.flow,code:'123456'},false),410);
 let d=await verify(i,await send(i,'email',{flow:b.flow,email}));
 await send(i,'create',{flow:d.flow,password});
 if(staff)execFileSync('psql',['-X','-v','ON_ERROR_STOP=1','-h','127.0.0.1','-p','55435','-U','fincore','-d','fincore_sandbox','-c',
   "update user_accounts set role='ADMIN', token_version=token_version+1 where role='BORROWER' and email='app2@example.com' and customer_id is null"],{env:{PGPASSWORD:process.env.DB_PASSWORD,PATH:process.env.PATH}});
 const u=await verify(i,await send(i,'login',{identifier,password}));
 const headers={Authorization:'Bearer '+u.accessToken,'Content-Type':'application/json'};
 return async(path,data,method=data===undefined?'GET':'POST')=>{
   let r=await fetch(url+path,{headers,method,body:data?JSON.stringify(data):undefined});
   console.log(method,path.replace(/[a-f0-9-]{30,}/g,'id'),r.status);
   assert(r.ok);const t=await r.text();return t?JSON.parse(t):{};
 }
}
assert.equal(await send(10,'signup',{identifier:'7111111111'},false),403);
const b=await api(1,false),s=await api(2,true);
await b('customers',{email:'app1@example.com',phoneNumber:'7000000001',fullName:'Applicant One'});
await b('account/profile',{city:'Bengaluru',occupation:'Developer',photo:''},'PUT');
let a=await b('loan-applications',{requestedAmount:'5000',requestedTenureMonths:'12',purpose:'Home office'});
const p='loan-applications/'+a.id, ops='operations/'+p;
await b(p,{requestedAmount:'5000',requestedTenureMonths:'12',purpose:'Home office'},'PATCH');
await b(p+'/submit',null);
await s('operations/loan-applications?status=SUBMITTED&page=0&size=20');
await s(ops+'/start-review',null);
await s(ops+'/decision',{decision:'APPROVED',reason:'Pilot review'});
let o=await s(ops+'/offers',{principalAmount:'5000',annualInterestRate:'10.5',tenureMonths:'12'});
const f='loan-offers/'+o.id;
await s('operations/'+f+'/issue',null);
await b(p+'/offers');await b(f+'/schedule');await b(f+'/accept',null);
let path=ops+'/offers/'+o.id+'/demo-servicing';
await s(path+'/disburse',null);await s(path+'/installments/1',null);
assert.equal((await b(f+'/demo-servicing')).installments.length,12);
assert.equal((await b('account/requests'))[0].installment_number,2);
await s(path+'/disburse',null);
await s(path+'/installments/1',null);
const initial=await b(f+'/demo-servicing');
assert.equal(initial.principalAmount,5000);
assert.equal(initial.recordedPayments,initial.installments[0].amount);
for(let i=2;i<=12;i++)await s(path+'/installments/'+i,null);
const paid=await b(f+'/demo-servicing');
assert.equal(paid.status,'DEMO_REPAID');
assert.equal(paid.remainingDemoRepayment,0);
assert.equal(paid.recordedPayments,paid.totalContractualRepayment);
assert.equal((await b('account/requests')).length,0);
console.log('PASS sandbox 5000, duplicate records, 12 installments, zero remaining');
