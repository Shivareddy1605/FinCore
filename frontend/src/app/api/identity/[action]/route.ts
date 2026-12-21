import {NextRequest,NextResponse} from 'next/server';
import {cookies} from 'next/headers';
import {backend,COOKIE,trustedOrigin} from '@/lib/session';
const reply=(message:string,status:number)=>NextResponse.json({message},{status,headers:{'Cache-Control':'no-store'}});
export async function POST(req:NextRequest,{params}:{params:Promise<{action:string}>}){
 const {action}=await params;
 if(!['code','verify','reset'].includes(action))return reply('Unknown action',404);
 if(!trustedOrigin(req.headers.get('origin'),req.nextUrl.origin))return reply('Use the registered app address.',403);
 if(!req.headers.get('content-type')?.startsWith('application/json'))return reply('JSON required',415);
 const body=await req.text();
 if(body.length>1500)return reply('Request too large',413);
 const headers:Record<string,string>={'Content-Type':'application/json'};
 if(action==='verify'){
  const token=(await cookies()).get(COOKIE)?.value;
  if(!token)return reply('Sign in again.',401);
  headers.Authorization='Bearer '+token;
 }
 try{
  const res=await fetch(backend()+'/api/'+(action==='verify'?'account/verify':'auth/'+action),{method:'POST',headers,body,redirect:'error',cache:'no-store',signal:AbortSignal.timeout(10000)});
  if(!res.ok)return reply(res.status===503?'Email delivery is not configured.':action==='code'?'Check the email address.':'Code invalid or expired. Request a new code after one minute.',res.status);
  const out=reply('Complete',200);
  if(action==='reset')out.cookies.delete(COOKIE);
  return out;
 }catch{return reply('Connection failed. Please try again.',503)}
}
