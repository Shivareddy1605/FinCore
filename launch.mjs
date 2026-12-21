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
  const email=(process.argv[4]||'').trim().toLowerCase();
  if(!/^[a-z0-9._+-]+@[a-z0-9.-]+$/.test(email)) throw Error('Provide the verified email of a new staff-only account after the role');
  const result=run(['exec','-T','db','psql','-X','-v','ON_ERROR_STOP=1','-U','postgres','-d','fincore','-Atq'],
    `UPDATE user_accounts SET role='${role}',token_version=token_version+1 WHERE verified_mobile IS NOT NULL AND EXISTS(SELECT 1 FROM account_preferences WHERE user_id=user_accounts.id AND verified_at IS NOT NULL) AND email='${email}' AND role='BORROWER' AND status='ACTIVE' AND customer_id IS NULL RETURNING role;\n`);
  if(result.trim()!==role)throw Error('Staff provisioning failed');
  console.log('Sign in again as '+role);
}else run(mode==='stop'?['down']:mode==='status'?['ps']:['logs','--tail','80']);
