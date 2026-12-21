// Use only in a disposable local Compose environment. Creates synthetic records.
import {execFileSync} from 'node:child_process';
import assert from 'node:assert/strict';
import {randomBytes,randomInt} from 'node:crypto';
import {readFileSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
process.chdir(fileURLToPath(new URL('.',import.meta.url)));
const origin='http://localhost:3000';
assert.ok(readFileSync('.env.fincore','utf8').split(/\r?\n/).includes('PUBLIC_ORIGIN='+origin));
function staff(role){
  const lines=execFileSync(process.execPath,['launch.mjs','staff',role],{encoding:'utf8'}).trim().split(/\r?\n/);
  return {email:lines.at(-2),password:lines.at(-1)};
}
function session(){
  let cookie='';
  return async function send(path,body,expected){
    const response=await fetch('http://127.0.0.1:3000/api/'+path,{
      method:body?'POST':'GET',headers:{origin,cookie,'content-type':'application/json'},
      body:body?JSON.stringify(body):undefined,signal:AbortSignal.timeout(20000)
    });
    assert.ok(expected?response.status===expected:response.ok,path+' '+response.status);
    if(response.headers.has('set-cookie'))cookie=response.headers.get('set-cookie').split(';')[0];
    return response.json();
  };
}
const borrower=session(),ops=session(),admin=session();
const account={email:randomBytes(10).toString('hex')+'@example.com',password:randomBytes(20).toString('hex')};
await borrower('auth/register',account,201);
assert.equal((await borrower('auth/login',account)).destination,'/dashboard');
assert.equal((await ops('auth/login',staff('OPERATIONS'))).destination,'/operations');
assert.equal((await admin('auth/login',staff('ADMIN'))).destination,'/admin');
await borrower('staff/loan-applications',null,403);
await borrower('borrower/customers',{fullName:'Sample Borrower',email:account.email,phoneNumber:'9'+randomInt(100000000,1000000000)});
const app=await borrower('borrower/loan-applications',{requestedAmount:20000,requestedTenureMonths:12,purpose:'Home office'});
const path='loan-applications/'+app.id+'/';
await borrower('borrower/'+path+'submit',{});
await ops('staff/'+path+'start-review',{});
await ops('staff/'+path+'decision',{decision:'APPROVED',reason:'Sample record'});
const offer=await ops('staff/'+path+'offers',{principalAmount:20000,annualInterestRate:10.5,tenureMonths:12});
await ops('staff/loan-offers/'+offer.id+'/issue',{});
await borrower('borrower/loan-offers/'+offer.id+'/schedule');
await borrower('borrower/loan-offers/'+offer.id+'/accept',{});
const ledger='servicing/staff/'+app.id+'/'+offer.id+'/';
await ops(ledger+'disburse',{});
await Promise.all(Array.from({length:5},()=>ops(ledger+'installments/1',{})));
const state=await borrower('servicing/borrower/'+offer.id);
assert.equal(state.installments.filter(i=>i.demoPaymentRecordedAt).length,1);
console.log('Three roles, application, offer and simulated servicing passed.');
const incoming=await borrower('borrower/account/requests');
assert.equal(incoming[0].application_id,app.id);
assert.equal(incoming[0].installment_number,2);
assert.equal((await borrower('borrower/account/profile')).email,account.email);
for(let i=2;i<=12;i++) await ops(ledger+'installments/'+i,{});
assert.deepEqual(await borrower('borrower/account/requests'),[]);
console.log('Profile, automatic installment advance and closure passed.');
