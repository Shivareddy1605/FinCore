// Pipe the synthetic requests from VerifyGoogleCheck into this test.
const fs=require('fs'),vm=require('vm'),crypto=require('crypto'),assert=require('assert/strict');
const props={FINCORE_MAIL_SECRET:'a'.repeat(64)}, sent=[];
const context={
  PropertiesService:{getScriptProperties:()=>({getProperty:k=>props[k],setProperty:(k,v)=>props[k]=v})},
  Utilities:{Charset:{UTF_8:'utf8'},computeHmacSha256Signature:(m,k)=>Array.from(crypto.createHmac('sha256',k).update(m).digest())},
  MailApp:{getRemainingDailyQuota:()=>100,sendEmail:(...args)=>sent.push(args)},
  ContentService:{createTextOutput:x=>x},LockService:{getScriptLock:()=>({waitLock(){},releaseLock(){}})}
};
vm.runInNewContext(fs.readFileSync(__dirname+'/Code.gs','utf8'),context);
const send=contents=>context.doPost({postData:{contents}});
for(const line of fs.readFileSync(0,'utf8').trim().split('\n')){
  const raw=Buffer.from(line,'base64').toString();
  assert.equal(send(raw+'x'),'rejected');
  assert.equal(send(raw),'sent-'+raw.split('\n')[2]);
  assert.equal(send(raw),'rejected');
}
assert.equal(sent.length,4);
sent.forEach(([to,title,body],i)=>{assert.equal(to,'example@example.org');assert(body.includes(i<2?'012345.':'01234567.'))});
console.log('PASS Google mail mock, 4 stages, tampering, replay and redirect checks');
