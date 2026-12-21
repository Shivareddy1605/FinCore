'use client';
import {useEffect,useState} from 'react';
import Link from 'next/link';
import {ArrowUpRight,CalendarDays} from 'lucide-react';
type RequestRow={application_id:string;days:number;offer_id:string;purpose:string;installment_number:number;installment_amount:number;due_date:string};
function reminder(r:RequestRow){
 const day=r.due_date.replaceAll('-','');
 const stamp=new Date().toISOString().replace(/[-:]/g,'').split('.')[0]+'Z';
 const body=['BEGIN:VCALENDAR','VERSION:2.0','PRODID:-//FinCore//Planner//EN','BEGIN:VEVENT',
 'UID:'+r.offer_id+'-'+r.installment_number+'@fincore.invalid','DTSTAMP:'+stamp,'DTSTART;VALUE=DATE:'+day,
 'SUMMARY:Check FinCore practice installment','BEGIN:VALARM','TRIGGER:-P1D','ACTION:DISPLAY',
 'DESCRIPTION:Review your practice schedule','END:VALARM','END:VEVENT','END:VCALENDAR',''].join('\r\n');
 return 'data:text/calendar;charset=utf-8,'+encodeURIComponent(body);
}
export default function Requests({compact=false}:{compact?:boolean}){
 const [rows,set]=useState<RequestRow[]>(),[err,error]=useState(false);
 useEffect(()=>{const ctl=new AbortController();async function load(){
  try{const r=await fetch('/api/borrower/account/requests',{signal:ctl.signal,cache:'no-store'});if(!r.ok)throw Error();set(await r.json());error(false)}
  catch{if(!ctl.signal.aborted)error(true)}
 }void load();window.addEventListener('focus',load);return()=>{ctl.abort();window.removeEventListener('focus',load)}},[]);
 if(err)return <p>Cannot load requests. Please refresh.</p>;
 if(!rows)return <p>Checking upcoming installments…</p>;
 if(!rows.length)return <div className="balance"><CalendarDays/><h2>No installments due</h2><p>After demo disbursement, your next installment will appear here.</p><Link href="/dashboard/offers">Check offers →</Link></div>;
 return <>{rows.slice(0,compact?1:undefined).map(r=><article key={r.offer_id} className="balance">
 <div className="spread"><span>Next installment · {r.installment_number}</span><CalendarDays/></div>
 <strong>₹{Number(r.installment_amount).toLocaleString('en-IN',{minimumFractionDigits:2})}</strong>
 <p>{r.purpose} · {r.days<0?'Overdue':r.days===0?'Due today':'Due'} {new Date(r.due_date+'T00:00:00').toLocaleDateString('en-IN',{dateStyle:'medium'})}</p>
 <Link href={compact?'/dashboard/requests':'/dashboard/loans?application='+r.application_id}>{compact?'View requests':'View loan'} <ArrowUpRight size={18}/></Link>
 {!compact&&r.days>0&&<a className="calendar" href={reminder(r)} download={'FinCore-'+r.due_date+'.ics'}>Save calendar reminder</a>}</article>)}</>
}
