'use client';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useState } from 'react';
import { Brand, Notice, ThemeToggle } from './ui';
import Borrower from './borrower';
import Operations from './operations';
import type { Role } from '@/lib/session';
export default function Workspace({role}:{role:Role}) {
 const [collapsed,setCollapsed]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState('');const router=useRouter();
 async function logout(){if(busy)return;setBusy(true);setError('');try{const res=await fetch('/api/auth/logout',{method:'POST'});if(!res.ok)throw new Error();router.replace('/login');router.refresh()}catch{setError('Unable to sign out. Please retry.');setBusy(false)}}
 const borrower=role==='BORROWER';
 return <div className={`workspace ${collapsed?'collapsed':''}`}><aside className="sidebar"><Brand/><button onClick={()=>setCollapsed(!collapsed)} aria-label={collapsed?'Expand sidebar':'Collapse sidebar'}>{collapsed?'›':'‹'}</button><nav aria-label="Workspace navigation"><Link href={borrower?'/dashboard':role==='ADMIN'?'/admin':'/operations'} aria-current="page"><span>◫</span><span className="sidebar-label">Overview</span></Link>{(borrower?['Documents','Settings']:['Settings']).map(label=><span key={label} className="disabled-link"><span>▤</span><span className="sidebar-label">{label} · planned</span></span>)}{!borrower&&<><a href="#queue">Application queue</a><a href="#offers">Offer management</a></>}{borrower&&<><a href="#profile">Customer profile</a><a href="#loan-form">Apply for a loan</a><a href="#applications">Applications</a><a href="#loan-offers">Loan offers</a><Link href="/futurelab">FutureLab</Link></>}</nav><Link href="/support">Help</Link><button onClick={logout} disabled={busy}>{busy?'Signing out…':'Sign out'}</button></aside><main className="workspace-main rise"><div className="workspace-top"><p className="eyebrow">{role} WORKSPACE</p><ThemeToggle/></div><h1 className="editorial">{borrower?'Your financial overview.':role==='ADMIN'?'Administration.':'Operations workspace.'}</h1><Notice kind="success">Signed in. Your session was verified by FinCore.</Notice>{error&&<Notice kind="error">{error}</Notice>}{borrower?<Borrower/>:<Operations/>}</main></div>
}
