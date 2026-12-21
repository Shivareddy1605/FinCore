import {randomBytes} from 'node:crypto';
import {existsSync,writeFileSync,readFileSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {fileURLToPath} from 'node:url';
process.chdir(fileURLToPath(new URL('.', import.meta.url)));
const mode=process.argv[2]||'start';
const file='.env.fincore';
if(!['start','stop','staff','logs','status'].includes(mode)) throw Error('Use start, stop, staff, logs or status');
if(!existsSync(file)){
  if(mode!=='start') throw Error('Run node launch.mjs first');
  const origin=process.argv[3]||'http://localhost:3000';
  if(origin!=='http://localhost:3000' && !/^https:\/\/[a-z0-9.-]+$/.test(origin)) throw Error('Use a lowercase HTTPS origin without a trailing slash');
  writeFileSync(file,[
    'DB_ROOT_PASSWORD='+randomBytes(32).toString('hex'),
    'DB_PASSWORD='+randomBytes(32).toString('hex'),
    'JWT_SECRET='+randomBytes(48).toString('base64'),
    'PUBLIC_ORIGIN='+origin,''
  ].join('\n'),{mode:0o600,flag:'wx'});
}
const env={...process.env};
for(const line of readFileSync(file,'utf8').split(/\r?\n/)){
  const i=line.indexOf('=');
  if(i>0) env[line.slice(0,i)]=line.slice(i+1);
}
const origin=env.PUBLIC_ORIGIN;
if(mode==='start' && process.argv[3] && process.argv[3]!==origin)throw Error('Update PUBLIC_ORIGIN in .env.fincore first');
const args=['compose','--env-file',file,'-f','compose.yaml',...(origin.startsWith('https://')?['--profile','https']:[])];
function run(cmd,input){
  return execFileSync('docker',[...args,...cmd],{env,encoding:'utf8',input,stdio:input?['pipe','pipe','inherit']:'inherit'});
}
if(mode==='start'){
  run(['up','--build','-d','--wait','--wait-timeout','300']);
  console.log('FinCore demo at '+origin);
}else if(mode==='staff'){
  const role=process.argv[3];
  if(!['ADMIN','OPERATIONS'].includes(role))throw Error('Use node launch.mjs staff ADMIN or OPERATIONS');
  const email=role.toLowerCase()+'-'+randomBytes(8).toString('hex')+'@example.com';
  const password=randomBytes(20).toString('hex');
  const id=run(['exec','-T','web','node','--input-type=module','-'],`
    const r=await fetch('http://api:8080/api/auth/register',{method:'POST',
      headers:{'Content-Type':'application/json'},body:JSON.stringify(${JSON.stringify({email,password})})});
    if(r.status!==201)throw Error('Registration failed '+r.status);
    console.log((await r.json()).id);
  `).trim();
  if(!/^[0-9a-f-]{36}$/i.test(id)) throw Error('Missing account identifier');
  const result=run(['exec','-T','db','psql','-X','-v','ON_ERROR_STOP=1','-U','postgres','-d','fincore','-Atq'],
    `UPDATE user_accounts SET role='${role}' WHERE id='${id}' AND email='${email}' AND role='BORROWER' AND status='ACTIVE' AND customer_id IS NULL RETURNING role;\n`);
  if(result.trim()!==role)throw Error('Staff provisioning failed');
  console.log('Save privately. Shown once.\n'+email+'\n'+password);
}else run(mode==='stop'?['down']:mode==='status'?['ps']:['logs','--tail','80']);
