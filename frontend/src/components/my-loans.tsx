'use client';
import {useSearchParams} from 'next/navigation';
import { useEffect, useState } from 'react';
import {Card, Notice} from './ui';
import DemoServicing from './demo-servicing';

type Loan = {id:string; status:string; principalAmount:number; tenureMonths:number};
type App = {id:string; purpose:string; status:string};

export default function MyLoans({applications}:{applications:App[]}) {
  const query=useSearchParams(); const [chosen, choose] = useState(query.get('application') || '');
  const approved = applications.filter(a => a.status === 'APPROVED');
  const current = approved.find(a => a.id === chosen) ?? approved[0];
  return <section id="my-loans"><Card>
    <p className="eyebrow">LOANS &amp; STATEMENTS</p>
    <h2>My loans</h2>
    {!current ? <p>Once an application is approved, you can track its loan here.</p> : <>
      <label className="field">Approved application
        <select value={current.id} onChange={e=>choose(e.target.value)}>
          {approved.map(a=><option key={a.id} value={a.id}>{a.purpose} · {a.id.slice(0,8)}</option>)}
        </select>
      </label>
      <Accepted key={current.id} id={current.id}/>
    </>}
  </Card></section>;
}

function Accepted({id}:{id:string}) {
  const [loans,setLoans]=useState<Loan[]|null>(null);
  const [failed,setFailed]=useState(false);
  const [retry,setRetry]=useState(0);
  useEffect(()=>{
    const controller=new AbortController();
    async function fetchLoans(){
      try {
        const res=await fetch('/api/borrower/loan-applications/'+id+'/offers',
          {cache:'no-store',signal:controller.signal});
        if(!res.ok) throw new Error();
        const items:Loan[]=await res.json();
        if(!controller.signal.aborted) setLoans(items.filter(o=>o.status==='ACCEPTED'));
      } catch { if(!controller.signal.aborted) setFailed(true); }
    }
    void fetchLoans();
    return ()=>controller.abort();
  },[id,retry]);
  if(failed) return <><Notice kind="error">Cannot load loan details. Check your session.</Notice>
    <button className="action" onClick={()=>{setFailed(false);setRetry(n=>n+1)}}>Try again</button></>;
  if(!loans) return <p role="status">Checking accepted offers…</p>;
  if(!loans.length) return <><p>No offer accepted yet for this application.</p><a className="action" href="/dashboard/offers">Review loan offers →</a></>;
  return loans.map(o=><article key={o.id}>
    <h3>₹{Number(o.principalAmount).toLocaleString('en-IN')} · {o.tenureMonths} months</h3>
    <DemoServicing offerId={o.id}/>
  </article>);
}
