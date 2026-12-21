'use client';
import {useState,type FormEvent} from 'react';
import Link from 'next/link';
import {useRouter} from 'next/navigation';
import {Brand,Field,Notice,ThemeToggle} from './ui';
export default function Auth({register=false}:{register?:boolean}){
 const [email,setEmail]=useState(''),[password,setPassword]=useState(''),[confirmation,setConfirmation]=useState(''),[visible,setVisible]=useState(false),[error,setError]=useState(''),[busy,setBusy]=useState(false),[success,setSuccess]=useState(false);
 const router=useRouter();
 async function submit(e:FormEvent<HTMLFormElement>){
  e.preventDefault();if(busy||success)return;setError('');
  if(register&&password!==confirmation){setError('Passwords do not match.');return}
  setBusy(true);
  try{const res=await fetch('/api/auth/'+(register?'register':'login'),{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({email,password})});const data=await res.json();if(!res.ok){setError(data.message||'Request failed.');return}setPassword('');setConfirmation('');setSuccess(true);if(!register){router.replace(data.destination);router.refresh();}}
  catch{setError('Unable to connect. Please try again.')}finally{setBusy(false)}
 }

return <main className="auth"><aside className="auth-editorial"><Brand/><div className="rise"><p className="eyebrow">PRECISION FINANCE</p><h1>Your loans.<br/>One place.</h1><p>Borrow with clarity and confidence.</p></div><small>FINCORE • PRACTICE ACCOUNT</small></aside><section className="auth-panel"><div className="auth-top"><Link href="/">← Home</Link><ThemeToggle/></div><form onSubmit={submit} className="auth-form rise"><h2 className="editorial">{register?'Create account.':'Welcome back.'}</h2><p>{register?'Demo only. Use fictional details and a unique test password.':'Sign in to your FinCore workspace.'}</p>{register&&success&&<Notice kind="success">Account created. <Link href="/login">Sign in</Link> to continue.</Notice>}<Field label="Email address" type="email" autoComplete="email" required value={email} onChange={e=>setEmail(e.target.value)} placeholder="name@example.com"/><Field label="Password" type={visible?'text':'password'} autoComplete={register?"new-password":"current-password"} required value={password} onChange={e=>setPassword(e.target.value)}/><button type="button" className="text-button" onClick={()=>setVisible(!visible)}>{visible?'Hide':'Show'} password</button>{register&&<Field label="Confirm password" type={visible?'text':'password'} autoComplete="new-password" required value={confirmation} onChange={e=>setConfirmation(e.target.value)}/>} {error&&<Notice kind="error">{error}</Notice>}<button className="action" type="submit" disabled={busy||success}>{busy?'Please wait…':register?'Create account':'Sign in'}</button><p>{register?'Already registered?':'New to FinCore?'} <Link href={register?'/login':'/register'}>{register?'Sign in':'Create an account'}</Link></p>{!register&&<Link className="accent" href="/recover">Forgot password?</Link>}</form></section></main>}
