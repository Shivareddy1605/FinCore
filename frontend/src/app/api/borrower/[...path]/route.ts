import { NextRequest, NextResponse } from 'next/server';
import { cookies } from 'next/headers';
import { backend, claims, COOKIE, trustedOrigin } from '@/lib/session';

const json = (message: string, status: number) => NextResponse.json({message}, {status, headers:{'Cache-Control':'no-store'}});
const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
function allowed(p: string[], m: string) {
 if(p[0]==='account')return p.length===2&&((p[1]==='profile'&&['GET','PUT'].includes(m))||(p[1]==='requests'&&m==='GET'));
  if(p[0]==='customers') return (p.length===1 && m==='POST') || (p.length===2 && ((p[1]==='me' && m==='GET') || (uuid.test(p[1]) && ['GET','PUT'].includes(m))));
  if(p[0]==='loan-offers') return uuid.test(p[1]||'') && ((p.length===2 && m==='GET') || (p.length===3 && ((p[2]==='schedule' && m==='GET') || (p[2]==='accept' && m==='POST'))));
  if(p[0]==='loan-applications' && p.length===3 && uuid.test(p[1]) && p[2]==='offers' && m==='GET') return true;
  if(p[0]!=='loan-applications') return false;
  return (p.length===1 && ['GET','POST'].includes(m)) || (p.length===2 && uuid.test(p[1]) && ['GET','PATCH'].includes(m)) || (p.length===3 && uuid.test(p[1]) && ['submit','cancel'].includes(p[2]) && m==='POST');
}
async function forward(req:NextRequest,{params}:{params:Promise<{path:string[]}>}) {
  const {path}=await params; const method=req.method;
  if(!allowed(path,method)) return json('Not found.',404);
  if(method!=='GET' && !trustedOrigin(req.headers.get('origin'),req.nextUrl.origin)) return json('Request origin rejected.',403);
  const token=(await cookies()).get(COOKIE)?.value;
  const c=token?claims(token):null;
  if(!token||!c) return json('Sign in again to continue.',401);
  if(c.role!=='BORROWER') return json('Borrower access required.',403);
  let body: string|undefined;
  if(method!=='GET' && !(path.length===3)) {
    if(!req.headers.get('content-type')?.startsWith('application/json')) return json('JSON required.',415);
    try {body=await req.text(); if(body.length>(path[0]==='account'?102400:8192))return json('Request too large.',413); JSON.parse(body);}catch{return json('Invalid request.',400);}
  }
  try {
    const res=await fetch(`${backend()}/api/${path.join('/')}`,{method,headers:{Authorization:`Bearer ${token}`,Accept:'application/json',...(body===undefined?{}:{'Content-Type':'application/json'})},body,cache:'no-store',redirect:'error',signal:AbortSignal.timeout(12000)});
    if(!res.ok){const messages:Record<number,string>={400:'Check the entered values.',401:'Session expired. Sign in again.',403:'Access denied. Check your account or profile email.',404:'Record not found.',409:'Action conflicts with the current record or status. Refresh and review.',429:'Too many requests.'};return json(messages[res.status]||'Backend could not complete the request.',messages[res.status]?res.status:502);}
    return NextResponse.json(await res.json(),{status:res.status,headers:{'Cache-Control':'no-store'}});
  }catch{return json('Backend unavailable or response could not be read. Refresh before retrying a write.',503);}
}
export const GET=forward;
export const POST=forward;
export const PUT=forward;
export const PATCH=forward;
