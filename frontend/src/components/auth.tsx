'use client';
import Link from 'next/link';
import {useEffect,useState,type FormEvent} from 'react';
import {ArrowRight,Mail,Smartphone,ShieldCheck} from 'lucide-react';
import {Brand,Field,Notice,ThemeToggle} from './ui';

type Stage='signup'|'signin'|'linkStart'|'phone'|'address'|'email'|'password'|'login'|'link'|'created'|'linked';
const headings:Record<Stage,string>={
 signup:'Your mobile number',signin:'Welcome back',linkStart:'Add mobile sign-in',phone:'Verify your mobile',
 address:'Your email address',email:'Verify your email',password:'Create a password',login:'Confirm it’s you',
 link:'Verify your mobile',created:'Account created',linked:'Mobile verified'
};
export default function Auth({register=false,link=false}:{register?:boolean;link?:boolean}){
 const initial=link?'linkStart':register?'signup':'signin';
 const [stage,set]=useState<Stage>(initial),[flow,save]=useState(''),[identifier,id]=useState(''),[email,address]=useState('');
 const [password,pw]=useState(''),[confirm,repeat]=useState(''),[code,pin]=useState(''),[show,toggle]=useState(false);
 const [busy,wait]=useState(false),[error,fail]=useState(''),[channel,via]=useState(''),[local,preview]=useState(false),[seconds,count]=useState(0);
 const otp=['phone','email','login','link'].includes(stage);
 const index=['signup','phone','address','email','password'].indexOf(stage);
 const done=stage==='created'||stage==='linked';
 useEffect(()=>{if(!seconds)return;const t=setTimeout(()=>count(seconds-1),1000);return()=>clearTimeout(t)},[seconds]);
 async function submit(e:FormEvent,resend=false){
  e.preventDefault();if(busy)return;
  if(stage==='password'&&(password!==confirm||password.trim()===''||new TextEncoder().encode(password).length>72)){
   fail('Use matching passwords, up to 72 UTF-8 bytes.');return;
  }
  const action=resend?'resend':otp?'verify':stage==='address'?'email':stage==='password'?'create':stage==='signin'?'login':link?'link':'signup';
  const fields=resend?{}:otp?{code}:stage==='address'?{email:email.trim()}:stage==='password'?{password}:stage==='signin'?{identifier,password}:{identifier};
  wait(true);fail('');
  try{
   const response=await fetch('/api/auth/flow',{method:'POST',headers:{'Content-Type':'application/json',...(link?{'x-fincore-link':'1'}:{})},body:JSON.stringify({action,flow:flow||undefined,...fields})});
   const d=await response.json();
   if(!response.ok){fail(d.message);pin('');return}
   if(d.destination){window.location.replace(d.destination);return}
   if(!(d.stage in headings))throw Error();
   save(d.flow||'');set(d.stage);via(d.channel);preview(d.local);pin('');pw('');repeat('');toggle(false);
   count(['phone','email','login','link'].includes(d.stage)?60:0);
  }catch{fail('Could not connect. Check your internet and try again.')}finally{wait(false)}
 }
 const form=<form className="auth-form gate" onSubmit={submit}>
  {register&&index>=0&&<div><small>CREATE ACCOUNT · STEP {index+1} OF 5</small><progress aria-label="Registration progress" max={5} value={index+1}/></div>}
  <h1>{headings[stage]}</h1>
  {stage==='signin'&&<><p>Use your registered email or verified mobile number.</p>
   <Field label="Email or mobile number" autoComplete="username" autoCapitalize="none" maxLength={254} required value={identifier} onChange={e=>id(e.target.value)}/></>}
  {(stage==='signup'||stage==='linkStart')&&<><p>Use the Indian mobile number linked to your bank account. This code verifies access to your phone only.</p>
   <Field label="Mobile number" type="tel" unit="+91" autoComplete="tel-national" inputMode="numeric" required pattern="[6-9][0-9]{9}" title="Enter 10 digits starting with 6, 7, 8 or 9" maxLength={10} value={identifier} onChange={e=>id(e.target.value)}/></>}
  {stage==='address'&&<><p>Mobile verified. Add your email for sign-in and recovery.</p><Field label="Email address" type="email" autoComplete="email" required maxLength={254} value={email} onChange={e=>address(e.target.value)}/></>}
  {otp&&<><div className="pair">{channel==='SMS'?<Smartphone/>:<Mail/>}<strong>{channel==='SMS'?identifier:email||identifier}</strong></div>
   <p>{local?'Local preview. Open the newest code file in %LOCALAPPDATA%\\FinCorePreview\\mail on the server PC.':'Check your '+channel+' for a six-digit code.'} It expires in five minutes.</p>
   <Field label="One-time code" autoComplete="one-time-code" inputMode="numeric" required pattern="[0-9]{6}" maxLength={6} value={code} onChange={e=>pin(e.target.value.replace(/\D/g,''))}/></>}
  {(stage==='signin'||stage==='password')&&<>
   <Field label={register?'Password · 10–72 characters':'Password'} type={show?'text':'password'} required autoComplete={register?'new-password':'current-password'} minLength={register?10:1} maxLength={72} value={password} onChange={e=>pw(e.target.value)}/>
   {register&&<Field label="Confirm password" type={show?'text':'password'} required autoComplete="new-password" value={confirm} onChange={e=>repeat(e.target.value)}/>}
   <div className="spread"><button type="button" onClick={()=>toggle(!show)}>{show?'Hide':'Show'} password</button>{!register&&<Link href="/recover">Forgot password?</Link>}</div></>}
  {error&&<div role="alert"><Notice kind="error">{error}</Notice></div>}
  {done?<><ShieldCheck size={38}/><p>{link?'You can now sign in with your number.':'Your mobile and email are verified. Sign in to continue.'}</p>
   <a className="action" href={link?'/dashboard/profile':'/login'}>{link?'Back to profile':'Sign in'}</a></>:
   <button className="action" disabled={busy}>{busy?'Please wait…':otp?'Verify code':stage==='password'?'Create account':stage==='signin'?'Sign in':'Send code'}<ArrowRight size={17}/></button>}
  {otp&&<button type="button" disabled={busy||seconds>0} onClick={e=>submit(e,true)}>{seconds?'Resend in '+seconds+'s':'Resend code'}</button>}
  {!done&&stage!==initial&&<button type="button" disabled={busy} onClick={()=>{set(initial);save('');pin('');pw('');repeat('');fail('');address('')}}>Start again</button>}
  {!done&&!link&&<p>{register?'Already registered?':'New to FinCore?'} <Link href={register?'/login':'/register'}>{register?'Sign in':'Create account'}</Link></p>}
 </form>;
 if(link)return form;
 return <main className="auth"><aside className="auth-editorial"><Brand/><div><ShieldCheck size={44}/><h1>One account.<br/>Two ways in.</h1><p>Your sign-in code goes to the contact you choose.</p></div><small>Never share a verification code with anyone.</small></aside>
 <section className="auth-panel"><div className="auth-top"><Brand/><ThemeToggle/></div>{form}</section></main>
}
