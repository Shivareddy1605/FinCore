'use client';
import {useState,useEffect} from 'react';
import Link from 'next/link';
import {Field,Notice} from './ui';
import CodeForm from './code-form';
import {BadgeCheck,Camera,UserRound} from 'lucide-react';

type Info={mobile?:string;city:string;occupation:string;photo:string;email:string;verified:boolean};
export default function ProfileExtra({verify=false}:{verify?:boolean}){
 const [info,set]=useState<Info>(),[error,fail]=useState(''),[saved,ok]=useState(false),[busy,wait]=useState(false);
 useEffect(()=>{let active=true;fetch('/api/borrower/account/profile',{cache:'no-store'}).then(async r=>{if(!r.ok)throw Error();const data=await r.json();if(active)set(data)}).catch(()=>fail('Unable to load your profile. Sign in again.'));return()=>{active=false}},[]);
 if(!info)return <p>{error||'Loading personal details…'}</p>;
 if(verify)return <section className="card stack"><h1>Email verification</h1>{info.verified?<Notice kind="success">Verified · {info.email}</Notice>:<CodeForm account={info.email}/>}</section>;
 const edit=(patch:Partial<Info>)=>{ok(false);set({...info,...patch})};
 async function resize(file?:File){
  if(!file)return;
  wait(true);fail('');
  try{
   if(!['image/jpeg','image/png','image/webp'].includes(file.type)||file.size>5000000)throw Error();
   const img=await createImageBitmap(file);const c=document.createElement('canvas');c.width=c.height=224;
   const side=Math.min(img.width,img.height);
   c.getContext('2d')!.drawImage(img,(img.width-side)/2,(img.height-side)/2,side,side,0,0,224,224);
   img.close();edit({photo:c.toDataURL('image/jpeg',0.82)});
  }catch{fail('Choose a JPG, PNG or WebP under 5 MB.')}finally{wait(false)}
 }
 return <section className="card stack"><div className="pair">
 <span className="avatar" style={{backgroundImage:info.photo?'url('+info.photo+')':undefined}}>{!info.photo&&<UserRound/>}</span>
 <div><b>{info.email}</b><Link className="accent" href="/dashboard/verify"><BadgeCheck size={16}/>{info.verified?'Verified':'Verify email'}</Link></div></div>
 {info.mobile?<p>Verified sign-in number · {info.mobile}</p>:<Link className="accent" href="/dashboard/mobile">Add mobile sign-in</Link>}
 <label className="pair"><Camera size={18}/>Profile picture<input type="file" accept="image/png,image/jpeg,image/webp" disabled={busy} onChange={e=>resize(e.target.files?.[0])}/></label>
 {info.photo&&<button onClick={()=>edit({photo:''})}>Remove photo</button>}
 <Field label="City" maxLength={80} value={info.city} onChange={e=>edit({city:e.target.value})}/>
 <Field label="Occupation" maxLength={60} value={info.occupation} onChange={e=>edit({occupation:e.target.value})}/>
 {error&&<Notice kind="error">{error}</Notice>}{saved&&<Notice kind="success">Personal details saved.</Notice>}
 <button className="action" disabled={busy} onClick={async()=>{wait(true);fail('');try{
 const {photo,city,occupation}=info;
 const res=await fetch('/api/borrower/account/profile',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({photo,city,occupation})});
 if(!res.ok)throw Error();ok(true)
 }catch{fail('Could not save your details. Please retry.')}finally{wait(false)}}}>Save personal details</button></section>
}
