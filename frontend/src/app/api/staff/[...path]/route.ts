import { NextRequest, NextResponse } from 'next/server';
import { cookies } from 'next/headers';
import { backend, claims, COOKIE } from '@/lib/session';
const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const statuses=['SUBMITTED','UNDER_REVIEW','APPROVED','REJECTED'];
const reply=(message:string,status:number)=>NextResponse.json({message},{status,headers:{'Cache-Control':'no-store'}});
async function forward(req:NextRequest,{params}:{params:Promise<{path:string[]}>}){
 const {path:p}=await params;const m=req.method;
 const list=p.length===1&&p[0]==='loan-applications'&&m==='GET';
 const detail=p.length===2&&p[0]==='loan-applications'&&uuid.test(p[1])&&m==='GET';
 const appAction=p.length===3&&p[0]==='loan-applications'&&uuid.test(p[1])&&((p[2]==='offers'&&['GET','POST'].includes(m))||(['start-review','decision'].includes(p[2])&&m==='POST'));
 const offerAction=p.length===3&&p[0]==='loan-offers'&&uuid.test(p[1])&&['issue','withdraw','expire'].includes(p[2])&&m==='POST';
 if(!list&&!detail&&!appAction&&!offerAction)return reply('Not found.',404);
 if(m==='POST'&&req.headers.get('origin')!==(process.env.FINCORE_APP_ORIGIN||req.nextUrl.origin))return reply('Request origin rejected.',403);
 const token=(await cookies()).get(COOKIE)?.value;const c=token?claims(token):null;
 if(!token||!c)return reply('Sign in again.',401);
 if(!['OPERATIONS','ADMIN'].includes(c.role))return reply('Staff access required.',403);
 let query='';
 if(list){const q=req.nextUrl.searchParams;const status=q.get('status')||'SUBMITTED',page=q.get('page')||'0',size=q.get('size')||'20';if(!statuses.includes(status)||!/^\d{1,9}$/.test(page)||!/^\d{1,3}$/.test(size)||Number(size)<1||Number(size)>100)return reply('Invalid queue parameters.',400);query='?'+new URLSearchParams({status,page,size}).toString();}
 let body:string|undefined;
 if(m==='POST'&&['decision','offers'].includes(p[2])){if(!req.headers.get('content-type')?.startsWith('application/json'))return reply('JSON required.',415);try{body=await req.text();if(body.length>8192)return reply('Request too large.',413);JSON.parse(body);}catch{return reply('Invalid JSON.',400);}}
 try{const res=await fetch(`${backend()}/api/operations/${p.join('/')}${query}`,{method:m,headers:{Authorization:`Bearer ${token}`,Accept:'application/json',...(body===undefined?{}:{'Content-Type':'application/json'})},body,cache:'no-store',redirect:'error',signal:AbortSignal.timeout(12000)});
 if(!res.ok){const messages:Record<number,string>={400:'Check the entered values.',401:'Session expired. Sign in again.',403:'Staff access denied.',404:'Record not found.',409:'Action conflicts with current status or deadline. Refresh and review.',429:'Too many requests.'};return reply(messages[res.status]||'Backend could not complete the request.',messages[res.status]?res.status:502);}
 return NextResponse.json(await res.json(),{status:res.status,headers:{'Cache-Control':'no-store'}});
 }catch{return reply('Backend unavailable or response unreadable. Refresh before retrying a write.',503);}
}
export const GET=forward;
export const POST=forward;
