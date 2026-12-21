import {PublicShell,Card,Action} from '@/components/ui';
const topics=[
 ['How do I submit a request?', 'Create a borrower account using fictional details. Complete Customer profile, save a loan draft, then select Submit in Applications. A draft stays private until you submit it.'],
 ['Where is my decision?', 'Open Applications to check the current status. A staff member must review a submitted application.'],
 ['How do I accept an offer?', 'Go to Loan offers, select an approved application and open its repayment schedule. Review the total and expiry before confirming. An expired offer cannot be accepted.'],
 ['Where is my statement?', 'Open My loans and select an approved application with an accepted offer. Open repayment history and download the CSV. Recorded installments are simulated.'],
 ['Can I move money?', 'No. FinCore is a portfolio demonstration. Never enter real account details, identity documents or bank credentials.'],
 ['Having trouble signing in?', 'Use the same site address you registered on. Sign in again if your session expired. Borrowers can select Forgot password on the sign-in screen. Staff access is managed by the server owner. No live agent is connected.']
];
export default function Page(){return <PublicShell><section className="section rise">
<p className="eyebrow">FINCORE / HELP CENTRE</p><h1 className="editorial">How can we help?</h1>
<Card>{topics.map(([q,a])=><details key={q}><summary>{q}</summary><p>{a}</p></details>)}</Card>
<div className="actions"><Action href="/dashboard">Open workspace</Action><Action href="/calculator">Estimate repayments</Action></div>
</section></PublicShell>}
