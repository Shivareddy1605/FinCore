import { NextRequest, NextResponse } from 'next/server';
import { backend, claims, COOKIE, destination } from '@/lib/session';
const reply = (body: object, status=200) => NextResponse.json(body,{status,headers:{'Cache-Control':'no-store'}});
export async function POST(req: NextRequest,{params}:{params:Promise<{action:string}>}) {
  const {action}=await params;
  // Browser POSTs must originate from the application itself. Configure the public origin behind a reverse proxy.
  const origin=process.env.FINCORE_APP_ORIGIN || req.nextUrl.origin;
  if (req.headers.get('origin')!==origin) return reply({message:'Request origin rejected.'},403);
  const secure=origin.startsWith('https://');
  const options={httpOnly:true,secure,sameSite:'lax' as const,path:'/'};
  if(action==='logout') {const res=reply({message:'Signed out.'});res.cookies.set(COOKIE,'',{...options,maxAge:0});return res;}
  if(action!=='login'&&action!=='register') return reply({message:'Not found.'},404);
  if(!req.headers.get('content-type')?.startsWith('application/json')) return reply({message:'JSON required.'},415);
  let input: unknown;
  try { const raw=await req.text(); if(raw.length>4096)return reply({message:'Request too large.'},413);input=JSON.parse(raw); } catch{return reply({message:'Invalid request.'},400);}
  if(!input || typeof input!=='object' || !('email' in input) || !('password' in input) || typeof input.email!=='string' || typeof input.password!=='string') return reply({message:'Email and password are required.'},400);
  const email=input.email.trim(),password=input.password;
  if(!email||email.length>254||!password||password.length>72||(action==='register'&&(password.length<8||Buffer.byteLength(password,'utf8')>72)))return reply({message:'Check your email and password. New passwords must be 8–72 characters and at most 72 UTF-8 bytes.'},400);
  try {
    const upstream=await fetch(`${backend()}/api/auth/${action}`,{method:'POST',headers:{'Content-Type':'application/json','Accept':'application/json'},body:JSON.stringify({email,password}),cache:'no-store',signal:AbortSignal.timeout(12000),redirect:'error'});
    if(!upstream.ok){const messages:Record<number,string>={400:'Check your email and password requirements.',401:'Invalid email or password.',403:'Access denied.',409:'Account could not be registered. Try signing in.',429:'Too many attempts. Please try again later.'};const status=upstream.status;return reply({message:messages[status]||'Authentication service could not complete the request.'},messages[status]?status:502);}
    if(action==='register')return reply({message:'Account created. Sign in to continue.'},201);
    const data=await upstream.json();const c=typeof data.accessToken==='string'?claims(data.accessToken):null;
    if(!c||c.sub!==data.userId||c.role!==data.role)return reply({message:'Invalid authentication response.'},502);
    const res=reply({destination:destination(c.role)});
    res.cookies.set(COOKIE,data.accessToken,{...options,maxAge:Math.max(0,Math.floor(c.exp-Date.now()/1000))});
    return res;
  }catch{return reply({message:'Authentication service unavailable. Please try again.'},503);}
}
