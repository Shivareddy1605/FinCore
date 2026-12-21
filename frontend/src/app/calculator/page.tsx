import {PublicShell} from '@/components/ui';
import Calculator from '@/components/calculator';
import {Suspense} from 'react';
import {session} from '@/lib/session';
import {redirect} from 'next/navigation';
export default function Page(){return <Suspense fallback={<p>Checking session…</p>}><PrivateTool/></Suspense>}
async function PrivateTool(){if((await session()).state!=='valid')redirect('/login');return <PublicShell><section className="section rise"><p className="eyebrow">FINANCIAL PLANNING</p><h1 className="editorial">Loan calculator</h1><Calculator/></section></PublicShell>}
