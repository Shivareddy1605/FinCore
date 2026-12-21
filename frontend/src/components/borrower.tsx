'use client';
import Auth from './auth';
import {useEffect,useState,useRef,type FormEvent} from 'react';
import Link from 'next/link';
import {Tags,Wallet,Inbox,Calculator,ArrowUpRight,FileText,UserRound} from 'lucide-react';
import ProfileExtra from './profile-extra';
import Requests from './requests';
import MyLoans from './my-loans';
import LoanOffers from './loan-offers';
import {Card,Field,Notice} from './ui';

type Profile={id:string;fullName:string;email:string;phoneNumber:string;createdAt:string};
type Application={id:string;requestedAmount:number;requestedTenureMonths:number;purpose:string;status:string;createdAt:string;updatedAt:string};
class ApiError extends Error {constructor(public status:number,message:string){super(message);}}
async function api<T>(path:string,method='GET',data?:object):Promise<T>{
 const res=await fetch('/api/borrower/'+path,{method,cache:'no-store',...(data?{headers:{'Content-Type':'application/json'},body:JSON.stringify(data)}:{})});
 const result=await res.json(); if(!res.ok)throw new ApiError(res.status,result.message||'Request failed.');return result as T;
}
const money=(n:number)=>new Intl.NumberFormat('en-IN',{style:'currency',currency:'INR'}).format(n);
const message=(e:unknown)=>e instanceof Error?e.message:'Request failed.';
export default function Borrower({view}:{view:string}){
 const [profile,setProfile]=useState<Profile|null>(null),[apps,setApps]=useState<Application[]>([]),[loaded,setLoaded]=useState(false),[profileKnown,setProfileKnown]=useState(false),[error,setError]=useState(''),[success,setSuccess]=useState(''),[busy,setBusy]=useState(false),[expired,setExpired]=useState(false);
 const [name,setName]=useState(''),[email,setEmail]=useState(''),[phone,setPhone]=useState(''),[amount,setAmount]=useState(''),[tenure,setTenure]=useState('36'),[purpose,setPurpose]=useState(''),[edit,setEdit]=useState<string|null>(null),[confirm,setConfirm]=useState<{id:string;action:'submit'|'cancel'}|null>(null);
 const lock=useRef(false);
 function report(e:unknown){setError(message(e));if(e instanceof ApiError&&e.status===401)setExpired(true);}
 async function refresh(){
  const [p,a]=await Promise.allSettled([api<Profile>('customers/me'),api<Application[]>('loan-applications')]);
  if(p.status==='fulfilled'){setProfile(p.value);setName(p.value.fullName);setEmail(p.value.email);setPhone(p.value.phoneNumber);setProfileKnown(true);}
  else if(p.reason instanceof ApiError&&p.reason.status===404){setProfile(null);setProfileKnown(true);}else {setProfileKnown(false);report(p.reason);}
  if(a.status==='fulfilled'){setApps(a.value.slice().sort((x,y)=>y.createdAt.localeCompare(x.createdAt)));setLoaded(true);}else {setLoaded(false);report(a.reason);}
 }
 useEffect(()=>{let active=true;async function load(){const [p,a]=await Promise.allSettled([api<Profile>('customers/me'),api<Application[]>('loan-applications')]);if(!active)return;if(p.status==='fulfilled'){setProfile(p.value);setName(p.value.fullName);setEmail(p.value.email);setPhone(p.value.phoneNumber);setProfileKnown(true);}else if(p.reason instanceof ApiError&&p.reason.status===404){setProfileKnown(true);}else{setError(message(p.reason));if(p.reason instanceof ApiError&&p.reason.status===401)setExpired(true);}if(a.status==='fulfilled'){setApps(a.value.slice().sort((x,y)=>y.createdAt.localeCompare(x.createdAt)));setLoaded(true);}else{setError(message(a.reason));if(a.reason instanceof ApiError&&a.reason.status===401)setExpired(true);}}void load();return()=>{active=false;};},[]);
 async function perform(work:()=>Promise<void>){if(lock.current)return;lock.current=true;setBusy(true);setError('');setSuccess('');try{await work();}catch(e){report(e);}finally{lock.current=false;setBusy(false);}}
 function saveProfile(e:FormEvent){e.preventDefault();if(!name.trim()||!/^[6-9]\d{9}$/.test(phone)){setError('Enter a name and a valid 10-digit Indian mobile number.');return;}void perform(async()=>{const p=await api<Profile>(profile?'customers/'+profile.id:'customers',profile?'PUT':'POST',{fullName:name.trim(),email:email.trim(),phoneNumber:phone});setProfile(p);setName(p.fullName);setEmail(p.email);setPhone(p.phoneNumber);setSuccess('Profile saved.');});}
 function reset(){setEdit(null);setAmount('');setTenure('36');setPurpose('');}
 function saveDraft(e:FormEvent){e.preventDefault();if(!/^\d{1,13}(\.\d{1,2})?$/.test(amount)||Number(amount)<.01||!Number.isInteger(Number(tenure))||Number(tenure)<1||Number(tenure)>120||!purpose.trim()||purpose.trim().length>255){setError('Enter a valid amount, tenure of 1–120 months and purpose.');return;}void perform(async()=>{const a=await api<Application>(edit?'loan-applications/'+edit:'loan-applications',edit?'PATCH':'POST',{requestedAmount:amount,requestedTenureMonths:Number(tenure),purpose:purpose.trim()});setApps(old=>[a,...old.filter(x=>x.id!==a.id)]);reset();setSuccess('Draft saved. Open Applications to submit it.');});}
 function changeStatus(){if(!confirm)return;const {id,action}=confirm;void perform(async()=>{const a=await api<Application>(`loan-applications/${id}/${action}`,'POST');setApps(old=>old.map(x=>x.id===id?a:x));setConfirm(null);if(edit===id)reset();setSuccess(action==='submit'?'Application submitted.':'Application cancelled.');});}
 function editDraft(a:Application){setEdit(a.id);setAmount(String(a.requestedAmount));setTenure(String(a.requestedTenureMonths));setPurpose(a.purpose);window.scrollTo(0,0);}
 const shortcuts=[
  ['My loans','loans',Wallet],['Applications','applications',FileText],['Offers','offers',Tags],['Requests','requests',Inbox],['Calculator','/calculator',Calculator],['Profile','profile',UserRound]
 ] as const;
 return <div className="stack rise">
 {error&&<Notice kind="error">{error} <Link href="/login">Sign in again</Link></Notice>}
 {success&&<Notice kind="success">{success} {view==='apply'&&<Link href="/dashboard/applications">Open applications →</Link>}</Notice>}
 {!view&&<>
 <div className="spread"><h1>{profile?'Hi, '+profile.fullName.split(' ')[0]:'Welcome'}</h1><Link className="action" href="/dashboard/apply">Apply <ArrowUpRight size={17}/></Link></div>
 {profileKnown&&!profile?<Link className="balance" href="/dashboard/profile"><h2>Set up your profile</h2><p>Start with your contact details.</p><b>Get started →</b></Link>:<Requests compact/>}
 <h2>Quick access</h2><div className="shortcuts">{shortcuts.map(([t,k,Icon])=><Link key={k} href={k.startsWith('/')?k:'/dashboard/'+k}><Icon/>{t}</Link>)}</div>
 <div className="spread"><h2>Recent applications</h2><Link className="accent" href="/dashboard/applications">See all</Link></div>
 {!loaded?<p>Loading…</p>:!apps.length?<p>No applications yet.</p>:apps.slice(0,2).map(a=><Link className="spread item" key={a.id} href={a.status==='APPROVED'?'/dashboard/offers':'/dashboard/applications'}><span>{a.purpose}<small>{money(a.requestedAmount)} · {a.requestedTenureMonths} months</small></span><b>{a.status.replaceAll('_',' ')}</b></Link>)}
 </>}
 {view==='profile'&&<><h1>Profile</h1> <div id="profile"><Card><h2>Contact details</h2><p>{profile?'Update your contact details.':'Create your profile using the email registered with your account.'}</p>{!profileKnown?<p>Profile information is not available. Refresh account data.</p>:<form onSubmit={saveProfile} style={{display:'grid',gap:14,width:'100%'}}><Field label="Full name" required maxLength={100} value={name} onChange={e=>setName(e.target.value)}/><Field label="Account email" type="email" required maxLength={255} readOnly={!!profile} value={email} onChange={e=>setEmail(e.target.value)}/><Field label="Mobile number" type="tel" required pattern="[6-9][0-9]{9}" maxLength={10} value={phone} onChange={e=>setPhone(e.target.value)}/><button className="action" disabled={busy||expired}>{profile?'Update profile':'Create profile'}</button></form>}</Card></div><ProfileExtra/><Link href="/recover" className="accent">Reset password</Link></>}
 {view==='mobile'&&<Card><Auth link/></Card>}
 {view==='verify'&&<ProfileExtra verify/>}
 {view==='loans'&& (loaded?<MyLoans applications={apps}/>:<p>Loading loans…</p>)}
 {view==='offers'&& <LoanOffers applications={apps} available={loaded}/>}
 {view==='requests'&&<><h1>Payment requests</h1><p>Demo schedule · Monthly from disbursement. No money is collected.</p><Requests/></>}
 {(view==='apply'||edit)&& <div id="loan-form"><Card><h2>{edit?'Edit loan draft':'New loan application'}</h2><p>Save a draft first. Submission does not guarantee loan approval.</p>{!profile?<Notice kind="warning"><Link href="/dashboard/profile">Complete your contact details first →</Link></Notice>:<form onSubmit={saveDraft} style={{display:'grid',gap:14,width:'100%'}}><Field label="Requested amount" unit="₹" required inputMode="decimal" value={amount} onChange={e=>setAmount(e.target.value)}/><Field label="Repayment tenure" unit="Months" unitAfter type="number" min={1} max={120} required value={tenure} onChange={e=>setTenure(e.target.value)}/><label className="field">Loan purpose<textarea required maxLength={255} rows={3} value={purpose} onChange={e=>setPurpose(e.target.value)} style={{border:'1px solid var(--line)',borderRadius:4,padding:12,background:'var(--surface)',color:'var(--fg)',width:'100%'}}/></label><div className="actions"><button className="action" disabled={busy||expired||!loaded}>Save draft</button>{edit&&<button type="button" className="action" onClick={reset} disabled={busy}>Discard edits</button>}</div></form>}</Card></div>}
 {view==='applications'&&!edit&&<><div className="spread"><Link href="/dashboard/offers" className="accent">View offers →</Link><button onClick={()=>void perform(refresh)}>Refresh</button></div> <div id="applications"><Card><h2>Application history</h2>{!loaded?<p>Application data is unavailable. Refresh to retry.</p>:apps.length===0?<p>No applications yet.</p>:apps.map(a=><article key={a.id} style={{width:'100%',borderTop:'1px solid var(--line)',paddingTop:16,display:'grid',gap:9,overflowWrap:'anywhere'}}><div className="workspace-top"><h3>{money(a.requestedAmount)}</h3><strong>{a.status.replaceAll('_',' ')}</strong></div><p>{a.requestedTenureMonths} months · {a.purpose}</p><small>Application ID: {a.id}</small><small>Created: {new Date(a.createdAt).toLocaleString('en-IN')}</small><div className="actions">{a.status==='DRAFT'&&<><button className="action" disabled={busy||expired} onClick={()=>editDraft(a)}>Edit draft</button><button className="action" disabled={busy||expired} onClick={()=>setConfirm({id:a.id,action:'submit'})}>Submit</button></>}{['DRAFT','SUBMITTED'].includes(a.status)&&<button className="action" disabled={busy||expired} onClick={()=>setConfirm({id:a.id,action:'cancel'})}>Cancel application</button>}</div>{confirm?.id===a.id&&<div role="group" aria-label="Confirm application action" style={{display:'grid',gap:10}}><Notice kind="warning">{confirm.action==='submit'?'Submit this draft for review? Submitted applications cannot be edited.':'Cancel this application? This action cannot be undone.'}</Notice><div className="actions"><button className="action" disabled={busy||expired} onClick={changeStatus}>Confirm {confirm.action}</button><button className="action" disabled={busy} onClick={()=>setConfirm(null)}>Go back</button></div></div>}</article>)}</Card></div></>}
 </div>
}
