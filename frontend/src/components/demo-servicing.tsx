'use client';

import { useRef, useState } from 'react';
import { Notice } from './ui';

type Installment = {
  installmentNumber: number;
  amount: number;
  principal: number;
  interest: number;
  demoPaymentRecordedAt: string | null;
};
type Summary = {
  offerId: string;
  status: 'AWAITING_DEMO_DISBURSEMENT' | 'DEMO_ACTIVE' | 'DEMO_REPAID';
  principalAmount: number;
  totalContractualRepayment: number;
  recordedPayments: number;
  remainingDemoRepayment: number;
  demoDisbursementRecordedAt: string | null;
  installments: Installment[];
};
const money = (n: number) => new Intl.NumberFormat('en-IN', {
  style: 'currency', currency: 'INR',
}).format(n);
const date = (s: string) => new Date(s).toLocaleString('en-IN');
const labels: Record<Summary['status'], string> = {
  AWAITING_DEMO_DISBURSEMENT: 'Awaiting demo disbursement',
  DEMO_ACTIVE: 'Demo loan active',
  DEMO_REPAID: 'Demo repayment complete',
};

function statement(data: Summary) {
  const rows = [
    ['FinCore demo statement','No funds transferred'],
    ['Offer',data.offerId], ['Generated', new Date().toISOString()],
    ['Status',data.status], ['Principal INR',data.principalAmount],
    ['Total INR',data.totalContractualRepayment],['Recorded INR',data.recordedPayments],
    ['Remaining INR',data.remainingDemoRepayment],
    ['Installment','Amount INR','Principal INR','Interest INR','Recorded UTC'],
    ...data.installments.map(i=>[i.installmentNumber,i.amount,i.principal,i.interest,
      i.demoPaymentRecordedAt ? new Date(i.demoPaymentRecordedAt).toISOString() : 'Unrecorded'])
  ];
  const url=URL.createObjectURL(new Blob([rows.map(r=>r.join(',')).join('\r\n')],{type:'text/csv;charset=utf-8'}));
  const a=document.createElement('a');
  a.href=url;
  a.download='FinCore-demo-'+data.offerId+'.csv';
  a.click();
  setTimeout(()=>URL.revokeObjectURL(url),30000);
}

export default function DemoServicing({
  offerId, applicationId, staff = false,
}: { offerId: string; applicationId?: string; staff?: boolean }) {
  const [data, setData] = useState<Summary | null>(null);
  const [opened, setOpened] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [confirmation, setConfirmation] = useState<'disburse' | number | null>(null);
  const lock = useRef(false);
  const path = staff
    ? `/api/servicing/staff/${applicationId}/${offerId}`
    : `/api/servicing/borrower/${offerId}`;

  async function load(action?: 'disburse' | number) {
    if (lock.current) return;
    lock.current = true;
    setBusy(true);
    setOpened(true);
    setError('');
    setConfirmation(null);

    try {
      const suffix = action === 'disburse' ? '/disburse' :
        typeof action === 'number' ? `/installments/${action}` : '';
      const response = await fetch(path + suffix, {
        method: action === undefined ? 'GET' : 'POST', cache: 'no-store',
      });
      const result = await response.json();
      if (!response.ok) throw new Error(result.message || 'Request failed.');
      if (result.offerId !== offerId || !Array.isArray(result.installments) ||
          !Object.hasOwn(labels, result.status)) {
        throw new Error('Unexpected servicing response.');
      }
      setData(result as Summary);
    } catch (e) {
      setData(null);
      setError(e instanceof Error ? e.message : 'Unable to load servicing data.');
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  const next = data?.installments.find(i => !i.demoPaymentRecordedAt);
  const total = data?.installments.length || 0;
  const paid = data?.installments.filter(i => i.demoPaymentRecordedAt).length || 0;

  return <section aria-label="Demo repayment management"
    style={{ width: '100%', minWidth: 0, display: 'grid', gap: 12,
      borderTop: '1px solid var(--line)', paddingTop: 16 }}>
    <div className="workspace-top">
      <h4>Repayment management</h4>
      <button type="button" className="action" disabled={busy}
        onClick={() => void load()}>
        {busy ? 'Loading…' : opened ? 'Refresh repayment history' : 'View repayment history'}
      </button>
    </div>
    {opened && <small>Simulation only. No real funds are transferred or collected.</small>}
    {error && <Notice kind="error">{error}</Notice>}
    {data && <>
      <strong style={{ color: data.status === 'DEMO_REPAID' ? '#16a34a' : 'var(--fg)' }}>
        {labels[data.status]}
      </strong>
      <div className="cards">
        <div><small>Contractual repayment</small><h3>{money(data.totalContractualRepayment)}</h3></div>
        <div><small>Recorded demo payments</small><h3 style={{color:'#16a34a'}}>{money(data.recordedPayments)}</h3></div>
        <div><small>Remaining contractual amount</small><h3>{money(data.remainingDemoRepayment)}</h3></div>
      </div>
      <p>{paid} of {total} installments recorded</p>
      {next && data.demoDisbursementRecordedAt && <p>Next installment · #{next.installmentNumber} · {money(next.amount)}</p>}
      <div><button className="action" disabled={busy} onClick={()=>statement(data)}>Download statement (CSV)</button></div>
      <progress value={paid} max={Math.max(total, 1)} aria-label="Demo repayment progress"
        style={{width:'100%',accentColor:'#16a34a'}} />
      {data.demoDisbursementRecordedAt
        ? <small>Demo disbursement recorded: {date(data.demoDisbursementRecordedAt)}</small>
        : <Notice kind="warning">No demo disbursement has been recorded.</Notice>}
      {staff && confirmation === null && <div className="actions">
        {!data.demoDisbursementRecordedAt &&
          <button type="button" className="action" disabled={busy}
            onClick={() => setConfirmation('disburse')}>Record demo disbursement</button>}
        {data.demoDisbursementRecordedAt && next &&
          <button type="button" className="action" disabled={busy}
            onClick={() => setConfirmation(next.installmentNumber)}>
            Record installment {next.installmentNumber}
          </button>}
      </div>}
      {staff && confirmation !== null && <div role="group" aria-label="Confirm demo ledger entry">
        <Notice kind="warning">{confirmation === 'disburse'
          ? `Record simulated disbursement of ${money(data.principalAmount)}?`
          : `Record full simulated repayment of installment ${confirmation} (${money(next?.amount ?? 0)})?`}
          {' '}This creates an immutable demo record.
        </Notice>
        <div className="actions">
          <button type="button" className="action" disabled={busy}
            onClick={() => void load(confirmation)}>Confirm demo entry</button>
          <button type="button" className="action" disabled={busy}
            onClick={() => setConfirmation(null)}>Cancel</button>
        </div>
      </div>}
      <div style={{overflowX:'auto',width:'100%'}}>
        <table style={{width:'100%',borderCollapse:'collapse',whiteSpace:'nowrap',fontSize:13}}>
          <thead><tr>{['Installment','Amount','Principal','Interest','Demo status'].map(h =>
            <th key={h} scope="col" style={{textAlign:'left',padding:8}}>{h}</th>)}</tr></thead>
          <tbody>{data.installments.map(i => <tr key={i.installmentNumber}>
            {[i.installmentNumber,money(i.amount),money(i.principal),money(i.interest),
              i.demoPaymentRecordedAt ? 'Recorded · '+date(i.demoPaymentRecordedAt) :
                data.demoDisbursementRecordedAt ? 'Not recorded' : 'Awaiting disbursement'].map((v,n) =>
              <td key={n} style={{padding:8,borderTop:'1px solid var(--line)'}}>{v}</td>)}
          </tr>)}</tbody>
        </table>
      </div>
    </>}
  </section>;
}
