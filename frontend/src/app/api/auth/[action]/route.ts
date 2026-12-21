import {NextRequest,NextResponse} from 'next/server';
import {backend,claims,COOKIE,destination,trustedOrigin} from '@/lib/session';
const reply=(body:object,status=200)=>NextResponse.json(body,{status,headers:{'Cache-Control':'no-store'}});
export async function POST(req:NextRequest,{params}:{params:Promise<{action:string}>}){
 const {action}=await params;
 const origin=trustedOrigin(req.headers.get('origin'),req.nextUrl.origin);
 if(!origin)return reply({message:'Request origin rejected.'},403);
 const options={httpOnly:true,secure:origin.startsWith('https://'),sameSite:'lax' as const,path:'/'};
 if(action==='logout'){
  const out=reply({message:'Signed out.'});out.cookies.set(COOKIE,'',{...options,maxAge:0});return out;
 }
 if(action!=='flow')return reply({message:'Use the updated sign-in screen.'},410);
 if(!req.headers.get('content-type')?.startsWith('application/json'))return reply({message:'JSON required.'},415);
 const body=await req.text();
 if(body.length>2048)return reply({message:'Request too large.'},413);
 const headers:Record<string,string>={'Content-Type':'application/json'};
 const token=req.cookies.get(COOKIE)?.value;
 if(token&&req.headers.get('x-fincore-link')==='1') headers.Authorization='Bearer '+token;
 try{
  const r=await fetch(backend()+'/api/auth/flow',{method:'POST',body,headers,cache:'no-store',redirect:'error',signal:AbortSignal.timeout(16000)});
  if(!r.ok){
   const reasons:Record<number,string>={400:'Check your details or code and try again.',401:'Check your sign-in details and start again.',403:'Account unavailable.',409:'This contact is already registered. Sign in instead.',410:'This step expired or was already used. Start again.',429:'Too many attempts. Wait at least a minute before retrying.',503:'Code delivery unavailable. Check the messaging configuration.'};
   return reply({message:reasons[r.status]||'Service unavailable. Try again.'},r.status);
  }
  const data=await r.json();
  if(!data.accessToken)return reply({stage:data.stage,flow:data.flow,channel:data.channel,local:data.local});
  const c=claims(data.accessToken);
  if(!c||c.sub!==data.userId||c.role!==data.role)return reply({message:'Invalid session.'},502);
  const out=reply({destination:destination(c.role)});
  out.cookies.set(COOKIE,data.accessToken,{...options,maxAge:Math.floor(c.exp-Date.now()/1000)});
  return out;
 }catch{return reply({message:'Unable to reach FinCore. Try again.'},503)}
}
