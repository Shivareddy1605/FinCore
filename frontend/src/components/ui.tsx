'use client';
import Link from 'next/link';
import {useTheme} from 'next-themes';
import {usePathname} from 'next/navigation';
import {useState, type ReactNode, type InputHTMLAttributes} from 'react';
export function Brand(){return <Link href="/" className="brand" aria-label="FinCore home"><span className="monogram" aria-hidden="true">F<span>C</span></span><span className="wordmark">FINCORE<small>PRECISION FINANCE</small></span></Link>}
export function Action({href,children}:{href:string;children:ReactNode}){return <Link className="action" href={href}>{children}<span aria-hidden="true">↗</span></Link>}
export function ThemeToggle(){const {setTheme}=useTheme();return <div className="theme-switch" aria-label="Colour theme"><button onClick={()=>setTheme('light')} aria-label="Light theme">☀</button><button onClick={()=>setTheme('dark')} aria-label="Dark theme">☾</button></div>}
const links=[['Home','/'],['Loans','/loans'],['FutureLab','/futurelab'],['About','/about'],['Support','/support']];
export function Header(){const path=usePathname();const [open,setOpen]=useState(false);return <header className="header"><div className="header-top"><Brand/><div className="header-actions"><ThemeToggle/><Action href="/login">Sign in</Action></div></div><button className="mobile-menu" aria-controls="public-navigation" onClick={()=>setOpen(!open)} aria-expanded={open}>Menu {open?'−':'+'}</button><nav id="public-navigation" className={`deck ${open?'open':''}`} aria-label="Main navigation">{links.map(([label,href])=><Link key={href} href={href} onClick={()=>setOpen(false)} aria-current={path===href?'page':undefined}>{label}</Link>)}</nav></header>}
export function Footer(){return <footer><Brand/><p>FinCore · Precision Finance</p><small>Development preview. Not a live lending service.</small></footer>}
export function PublicShell({children}:{children:ReactNode}){return <><Header/><main>{children}</main><Footer/></>}
export function Card({children}:{children:ReactNode}){return <section className="card">{children}</section>}
export function Field({label,unit,unitAfter,...props}:InputHTMLAttributes<HTMLInputElement>&{label:string;unit?:string;unitAfter?:boolean}){return <label className="field"><span>{label}</span><span className="field-frame">{unit&&!unitAfter&&<span className="unit">{unit}</span>}<input {...props}/>{unit&&unitAfter&&<span className="unit">{unit}</span>}</span></label>}
export function Notice({kind='info',children}:{kind?:'info'|'success'|'warning'|'error';children:ReactNode}){return <div className={`notice ${kind}`} role={kind==='error'?'alert':'status'}>{children}</div>}
export function LoadingTiles(){return <div className="loading" role="status"><div className="tiles">{['Accounts','Loans','Security','Workspace'].map((s,i)=><div key={s} style={{animationDelay:`${i*100}ms`}}>{s}</div>)}</div><p>Loading workspace…</p></div>}
export function ConfirmDialog({open,onClose,onConfirm,title,children}:{open:boolean;onClose:()=>void;onConfirm:()=>void;title:string;children:ReactNode}){return open?<dialog open className="confirm" aria-label={title} onKeyDown={e=>{if(e.key==='Escape')onClose()}}><h2>{title}</h2><div className="notice warning">{children}</div><div className="dialog-actions"><button onClick={onClose}>Cancel</button><button className="primary" onClick={onConfirm}>Confirm</button></div></dialog>:null}
