'use client';
import {useState, type FormEvent} from 'react';
import Link from 'next/link';
import {Field,Notice} from './ui';

export default function CodeForm({account}:{account?:string}){
 const [email,setEmail]=useState(account||''),[code,setCode]=useState(''),[password,setPassword]=useState('');
 const [sent,setSent]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState(''),[done,setDone]=useState(false);
 const purpose=account?'verify':'reset';
 async function run(e:FormEvent,resend=false){
  e.preventDefault(); if(busy)return;
  const request=!sent||resend;
  setBusy(true); setError('');
  try{
   const r=await fetch('/api/identity/'+(request?'code':purpose),{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(request?{email,purpose}:{email,code,...(!account?{password}:{})})});
   if(!r.ok)throw Error((await r.json()).message);
   if(request){setSent(true);setCode('')}else{setDone(true);setPassword('');setCode('')}
  }catch(err){setError(err instanceof Error?err.message:'Try again.')}finally{setBusy(false)}
 }
 if(done)return <><Notice kind="success">{account?'Email verified.':'Password updated. Your previous sessions have ended.'}</Notice><Link className="action" href={account?'/dashboard':'/login'}>{account?'Go home':'Sign in'}</Link></>;
 return <form className="stack" onSubmit={run}>
 <Field label="Borrower email" value={email} required readOnly={!!account||sent} type="email" onChange={e=>setEmail(e.target.value)}/>
 {sent&&<><Notice>If this email belongs to an active borrower, check for an eight-digit code. It expires in ten minutes.</Notice>
 <Field label="One-time code" autoComplete="one-time-code" inputMode="numeric" pattern="[0-9]{8}" maxLength={8} value={code} onChange={e=>setCode(e.target.value)} required/>
 {!account&&<Field type="password" required minLength={10} maxLength={72} label="New password · 10–72 characters, up to 72 bytes" autoComplete="new-password" value={password} onChange={e=>setPassword(e.target.value)}/>}</>}
 {error&&<Notice kind="error">{error}</Notice>}
 <button className="action" disabled={busy}>{busy?'Please wait…':!sent?'Send code':account?'Verify email':'Reset password'}</button>
 {sent&&<button disabled={busy} type="button" onClick={e=>run(e,true)}>Resend after 60 seconds</button>}
 </form>
}
