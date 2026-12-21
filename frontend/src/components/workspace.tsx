'use client';
import {useState,type ReactNode} from 'react';
import Link from 'next/link';
import {usePathname} from 'next/navigation';
import {House,Wallet,FileText,UserRound,LogOut,CircleHelp,Plus,Inbox,Tags,ClipboardList,Calculator,MailCheck} from 'lucide-react';
import {Brand,ThemeToggle,Notice} from './ui';
import type {Role} from '@/lib/session';
import Operations from './operations';
import AdminOverview from './admin-overview';
import Borrower from './borrower';

const personal=[
 ['Home','',House],['My loans','loans',Wallet],['Apply','apply',Plus],['Applications','applications',FileText],['Profile','profile',UserRound],
 ['Loan offers','offers',Tags],['Requests','requests',Inbox],['Verify email','verify',MailCheck]
] as const;
const staff=[['Overview','',House],['Queue','queue',ClipboardList]] as const;
export default function Workspace({role,applicationDetails}:{role:Role;applicationDetails?:ReactNode}){
 const path=usePathname(),user=role==='BORROWER',base=user?'/dashboard':role==='ADMIN'?'/admin':'/operations';
 const view=path.split('/')[2]||'';
 const links=user?personal:staff;
 const [error,setError]=useState('');
 async function logout(){
  try{const r=await fetch('/api/auth/logout',{method:'POST'});if(r.ok){location.replace('/login');return}}catch{}
  setError('Sign out failed. Please try again.');
 }
 const nav=links.map(([title,key,Icon])=><Link key={key} href={base+(key?'/'+key:'')} aria-current={view===key?'page':undefined}><Icon size={21}/>{title}</Link>);
 return <div className="shell">
 <aside><Brand/><nav>{nav}<Link href="/calculator"><Calculator/>Calculator</Link><Link href="/support"><CircleHelp/>Help</Link></nav>
 <button onClick={logout}><LogOut/>Sign out</button></aside>
 <main className="desk">
 <div className="toolbar"><Brand/><small>{role.toLowerCase()} · practice mode</small><ThemeToggle/><Link aria-label="Help" href="/support"><CircleHelp/></Link><button onClick={logout} aria-label="Sign out"><LogOut/></button></div>
 {error&&<Notice kind="error">{error}</Notice>}
 {user?<Borrower key={path} view={view}/>:applicationDetails??(view==='queue'?<Operations/>:<><h1>{role==='ADMIN'?'Administration':'Operations'}</h1><AdminOverview/><Link className="action" href={base+'/queue'}>Open application queue →</Link></>)}
 </main><nav className="dock">{nav.slice(0,5)}</nav>
 </div>
}
