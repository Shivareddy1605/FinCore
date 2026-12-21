import {Action,PublicShell} from '@/components/ui';
import Calculator from '@/components/calculator';
export default function Home(){
 return <PublicShell><section className="entry rise">
 <div className="intro"><p className="eyebrow">FINCORE / LOAN PLANNER</p>
 <h1>What fits your monthly budget?</h1>
 <p>Choose an amount and a term to see the installment and total interest before you apply.</p>
 <div className="actions"><Action href="/register">Create account</Action><Action href="/dashboard">Open workspace</Action></div>
 <small>Practice accounts only. Use fictional details. No real funds move.</small></div>
 <div className="plan"><Calculator/></div></section></PublicShell>
}
