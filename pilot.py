"""Private pilot bootstrap for one Linux host. Configuration stays on that host."""
import base64, getpass, json, os, pathlib, re, secrets, subprocess, sys, time, urllib.request
os.chdir(pathlib.Path(__file__).resolve().parent)
os.umask(0o077)
cfg = pathlib.Path('.env.pilot')
cmd = ['docker','compose','--env-file',str(cfg),'-f','compose.pilot.yaml']
def run(*args,**kw):
    return subprocess.run(cmd+list(args),check=True,**kw)
def ask(label,fmt):
    v = getpass.getpass(label+' (hidden): ').strip()
    if not re.fullmatch(fmt,v): raise SystemExit('Invalid '+label)
    return v
def contacts():
    return ask('Invited 10-digit mobile numbers, comma-separated',r'[6-9][0-9]{9}(?:,[6-9][0-9]{9}){0,104}')
def setup():
    if cfg.exists(): raise SystemExit('Existing configuration preserved. Use start.')
    host=input('Public DNS name, without https://: ').strip().lower()
    if not re.fullmatch(r'[a-z0-9][a-z0-9.-]{0,190}\.[a-z]{2,24}',host):raise SystemExit('Invalid hostname')
    settings = dict(PUBLIC_ORIGIN='https://'+host,DB_ROOT_PASSWORD=secrets.token_hex(32),
        DB_PASSWORD=secrets.token_hex(32),JWT_SECRET=base64.b64encode(secrets.token_bytes(48)).decode(),
        TWILIO_ACCOUNT_SID=ask('Twilio SID',r'AC[a-fA-F0-9]{32}'),
        TWILIO_AUTH_TOKEN=ask('Twilio token',r'[a-zA-Z0-9_-]{16,128}'),
        TWILIO_FROM=ask('Approved SMS sender',r'[+a-zA-Z0-9]{3,20}'),
        RESEND_API_KEY=ask('Resend key',r're_[a-zA-Z0-9_-]+'),
        FINCORE_FROM=ask('Verified sender email',r'[a-zA-Z0-9._+-]+@[a-zA-Z0-9.-]+'),
        FINCORE_INVITED=contacts())
    with cfg.open('x') as f:
        for k,v in settings.items():print(k+'='+v,file=f)
mode=sys.argv[1] if len(sys.argv)>1 else 'help'
if mode=='setup':setup()
if mode not in ['setup','start','status','staff','invite','stop']:
    raise SystemExit('Use python3 pilot.py setup | start | status | staff | invite | stop')
if not cfg.exists():raise SystemExit('Run setup first')
settings=dict(line.split('=',1) for line in cfg.read_text().splitlines() if '=' in line)
if mode=='invite':
    settings['FINCORE_INVITED']=','.join(sorted(set((settings['FINCORE_INVITED']+','+contacts()).split(','))))
    tmp=pathlib.Path('.env.pilot.tmp')
    with tmp.open('x') as f:
        for k,v in settings.items():print(k+'='+v,file=f)
    tmp.replace(cfg)
if mode in ['start','setup','invite']:
    run('up','-d','--build')
    origin=settings['PUBLIC_ORIGIN']
    for _ in range(45):
        try:
            with urllib.request.urlopen(origin+'/api/health',timeout=4) as response:
                result=json.load(response)
                if result.get('application')=='FinCore API' and result.get('status')=='UP' and response.geturl()==origin+'/api/health':
                    print('Healthy. Publish only this line in android/pilot-origin.txt after review:',origin)
                    break
        except (OSError,ValueError):pass
        time.sleep(4)
    else:raise SystemExit('Public health check failed. Check DNS, firewall and docker compose logs before activation.')
elif mode=='staff':
    email=ask('Verified dedicated staff email',r'[a-z0-9._+-]+@[a-z0-9.-]+')
    role=input('Role ADMIN or OPERATIONS: ').strip()
    if role not in ('ADMIN','OPERATIONS'):raise SystemExit('Invalid role')
    sql=("UPDATE user_accounts SET role='"+role+"',token_version=token_version+1 WHERE email='"+email+
         "' AND role='BORROWER' AND status='ACTIVE' AND customer_id IS NULL AND verified_mobile IS NOT NULL "
         "AND EXISTS(SELECT 1 FROM account_preferences WHERE user_id=user_accounts.id AND verified_at IS NOT NULL) RETURNING role;")
    res=run('exec','-T','db','psql','-X','-U','postgres','-d','fincore','-Atq','-v','ON_ERROR_STOP=1',input=sql,text=True,capture_output=True)
    if res.stdout.strip()!=role:raise SystemExit('No eligible account. Verify signup first.')
    print('Staff provisioned. Sign in again.')
elif mode=='status':run('ps')
elif mode=='stop':run('stop')
