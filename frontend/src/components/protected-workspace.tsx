import { Suspense } from 'react';
import { redirect } from 'next/navigation';
import Link from 'next/link';
import { session,destination,type Role } from '@/lib/session';
import Workspace from './workspace';
import { LoadingTiles } from './ui';
async function Verified({role}:{role:Role}) {
 const s=await session();
 if(s.state==='invalid')redirect('/login');
 if(s.state!=='valid')return <main className="workspace-main"><h1>Service unavailable</h1><p>FinCore could not verify your session. Ensure the backend is running and reload this page.</p><Link href="/login">Return to sign in</Link></main>;
 if(s.role!==role)redirect(destination(s.role));
 return <Workspace role={s.role}/>;
}
export default function ProtectedWorkspace({role}:{role:Role}){return <Suspense fallback={<LoadingTiles/>}><Verified role={role}/></Suspense>}
