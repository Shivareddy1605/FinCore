'use client';

import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useRouter, usePathname } from 'next/navigation';
import Link from 'next/link';
import { Card, Field, Notice } from './ui';
import DemoServicing from './demo-servicing';

type Application = {
  id: string;
  requestedAmount: number;
  requestedTenureMonths: number;
  purpose: string;
  status: string;
  createdAt: string;
  updatedAt: string;
};

type Offer = {
  id: string;
  applicationId: string;
  version: number;
  principalAmount: number;
  annualInterestRate: number;
  tenureMonths: number;
  totalInterest: number;
  totalRepayment: number;
  status: string;
  expiresAt: string | null;
  issuedAt: string | null;
};

type Page = {
  content: Application[];
  totalElements?: number;
  totalPages?: number;
  page?: {
    totalElements: number;
    totalPages: number;
  };
};

const statuses = [
  'SUBMITTED',
  'UNDER_REVIEW',
  'APPROVED',
  'REJECTED'
] as const;

type Status = typeof statuses[number];

class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

async function api<T>(
  path: string,
  method = 'GET',
  data?: object
): Promise<T> {
  const res = await fetch('/api/staff/' + path, {
    method,
    cache: 'no-store',
    ...(data
      ? {
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify(data)
        }
      : {})
  });

  const result = await res.json();

  if (!res.ok) {
    throw new ApiError(
      res.status,
      result.message || 'Request failed.'
    );
  }

  return result as T;
}

const money = (n: number) =>
  new Intl.NumberFormat('en-IN', {
    style: 'currency',
    currency: 'INR'
  }).format(n);

const label = (s: string) => s.replaceAll('_', ' ');

const formStyle = {
  display: 'grid',
  gap: 14,
  width: '100%'
} as const;

const uuidPattern =
  /^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/;

export default function Operations({
  applicationId
}: {
  applicationId?: string;
} = {}) {
  const router = useRouter();
  const pathname = usePathname();

  const detailMode = applicationId !== undefined;
  const adminQueue = pathname === '/admin' && !detailMode;

  const [status, setStatus] = useState<Status>('SUBMITTED');
  const [page, setPage] = useState(0);
  const [queue, setQueue] = useState<Page | null>(null);
  const [selected, setSelected] = useState<Application | null>(null);
  const [offers, setOffers] = useState<Offer[] | null>(null);
  const [id, setId] = useState(applicationId || '');

  const [reason, setReason] = useState('');
  const [principal, setPrincipal] = useState('');
  const [rate, setRate] = useState('10.5');
  const [tenure, setTenure] = useState('36');
  const [busy, setBusy] = useState(true);
  const [error, setError] = useState('');
  const [success, setSuccess] = useState('');
  const [expired, setExpired] = useState(false);

  const [confirmation, setConfirmation] = useState<{
    text: string;
    run: () => Promise<void>;
  } | null>(null);

  const lock = useRef(false);

  function report(e: unknown) {
    setError(
      e instanceof Error ? e.message : 'Request failed.'
    );

    if (e instanceof ApiError && e.status === 401) {
      setExpired(true);
    }
  }

  async function perform(work: () => Promise<void>) {
    if (lock.current) return;

    lock.current = true;
    setBusy(true);
    setError('');
    setSuccess('');

    try {
      await work();
    } catch (e) {
      report(e);
    } finally {
      lock.current = false;
      setBusy(false);
    }
  }

  async function loadQueue(s: Status, p: number) {
    setQueue(null);

    const result = await api<Page>(
      `loan-applications?status=${s}&page=${p}&size=20`
    );

    if (!Array.isArray(result.content)) {
      throw new Error('Unexpected queue response.');
    }

    setQueue(result);
  }

  async function loadSelected(
    targetId: string,
    initialize = false
  ) {
    if (!uuidPattern.test(targetId)) {
      throw new Error('Invalid application ID.');
    }

    setOffers(null);

    const a = await api<Application>(
      'loan-applications/' + targetId
    );

    setSelected(a);
    setId(a.id);

    if (initialize) {
      setPrincipal(String(a.requestedAmount));
      setTenure(String(a.requestedTenureMonths));
      setReason('');
    }

    if (a.status === 'APPROVED') {
      setOffers(
        await api<Offer[]>(
          `loan-applications/${a.id}/offers`
        )
      );
    }
  }

  useEffect(() => {
    let active = true;

    async function initialize() {
      try {
        if (applicationId !== undefined) {
          if (!uuidPattern.test(applicationId)) {
            throw new Error('Invalid application ID.');
          }

          const a = await api<Application>(
            'loan-applications/' + applicationId
          );

          if (!active) return;

          setSelected(a);
          setId(a.id);
          setPrincipal(String(a.requestedAmount));
          setTenure(String(a.requestedTenureMonths));

          if (a.status === 'APPROVED') {
            const result = await api<Offer[]>(
              `loan-applications/${a.id}/offers`
            );

            if (active) setOffers(result);
          }
        } else {
          const result = await api<Page>(
            'loan-applications?status=SUBMITTED&page=0&size=20'
          );

          if (!Array.isArray(result.content)) {
            throw new Error('Unexpected queue response.');
          }

          if (active) setQueue(result);
        }
      } catch (e) {
        if (active) report(e);
      } finally {
        if (active) setBusy(false);
      }
    }

    void initialize();

    return () => {
      active = false;
    };
  }, [applicationId]);

  function changeQueue(s: Status, p: number) {
    setStatus(s);
    setPage(p);
    void perform(() => loadQueue(s, p));
  }

  function open(targetId: string) {
    if (!uuidPattern.test(targetId)) {
      setError('Invalid application ID.');
      return;
    }

    if (adminQueue) {
      router.push(`/admin/applications/${targetId}`);
      return;
    }

    setSelected(null);
    setOffers(null);
    setConfirmation(null);

    void perform(() => loadSelected(targetId, true));
  }

  function appAction(
    action: 'start-review' | 'decision',
    decision?: 'APPROVED' | 'REJECTED'
  ) {
    if (!selected) return;

    const targetId = selected.id;

    if (
      decision &&
      (!reason.trim() || reason.trim().length > 1000)
    ) {
      setError('Enter a decision reason of 1–1000 characters.');
      return;
    }

    setConfirmation({
      text: decision
        ? `Record ${decision.toLowerCase()} decision? This final decision cannot be undone through this workspace.`
        : 'Start review? The borrower will no longer be able to cancel this application.',

      run: async () => {
        const a = await api<Application>(
          `loan-applications/${targetId}/${action}`,
          'POST',
          decision
            ? { decision, reason: reason.trim() }
            : undefined
        );

        setSelected(a);
        setSuccess('Application updated: ' + label(a.status));

        await loadSelected(targetId);

        if (!detailMode) {
          await loadQueue(status, page);
        }
      }
    });
  }

  function createOffer(e: FormEvent) {
    e.preventDefault();

    if (!selected || selected.status !== 'APPROVED') return;

    const targetId = selected.id;

    if (
      !/^\d{1,13}(\.\d{1,2})?$/.test(principal) ||
      Number(principal) <= 0 ||
      !/^\d{1,3}(\.\d{1,4})?$/.test(rate) ||
      !Number.isInteger(Number(tenure)) ||
      Number(tenure) < 1 ||
      Number(tenure) > 120
    ) {
      setError(
        'Enter a positive principal, non-negative annual rate and tenure of 1–120 months.'
      );
      return;
    }

    setConfirmation({
      text: 'Create a draft offer with these terms? It will not be visible to the borrower until issued.',

      run: async () => {
        await api<Offer>(
          `loan-applications/${targetId}/offers`,
          'POST',
          {
            principalAmount: principal,
            annualInterestRate: rate,
            tenureMonths: Number(tenure)
          }
        );

        setSuccess('Draft offer created.');
        await loadSelected(targetId);
      }
    });
  }

  function offerAction(
    o: Offer,
    action: 'issue' | 'withdraw' | 'expire'
  ) {
    if (!selected) return;

    const targetId = selected.id;

    setConfirmation({
      text: `Confirm ${action} of offer version ${o.version}? The backend will validate eligibility.`,

      run: async () => {
        await api<Offer>(
          `loan-offers/${o.id}/${action}`,
          'POST'
        );

        setSuccess('Offer updated.');
        await loadSelected(targetId);
      }
    });
  }

  const disabled = busy || expired || !!confirmation;

  const pages =
    queue?.totalPages ?? queue?.page?.totalPages ?? 0;

  const total =
    queue?.totalElements ?? queue?.page?.totalElements;

  return (
    <>
      <div className="actions">
        <button
          className="action"
          disabled={disabled}
          onClick={() =>
            void perform(async () => {
              if (!detailMode) {
                await loadQueue(status, page);
              }

              const targetId = applicationId ?? selected?.id;

              if (targetId) {
                await loadSelected(targetId, !selected);
              }
            })
          }
        >
          Refresh records <span>↻</span>
        </button>
      </div>

      {error && (
        <Notice kind="error">
          {error}
          {expired && <Link href="/login">Sign in again</Link>}
        </Notice>
      )}

      {success && <Notice kind="success">{success}</Notice>}

      {confirmation && (
        <Card>
          <div role="group" aria-label="Confirm staff action">
            <Notice kind="warning">
              {confirmation.text}
            </Notice>

            <div className="actions">
              <button
                className="action"
                disabled={busy || expired}
                onClick={() => {
                  const run = confirmation.run;
                  setConfirmation(null);
                  void perform(run);
                }}
              >
                Confirm <span>↗</span>
              </button>

              <button
                className="action"
                disabled={busy}
                onClick={() => setConfirmation(null)}
              >
                Go back
              </button>
            </div>
          </div>
        </Card>
      )}

      {!detailMode && (
        <div id="queue">
          <Card>
            <h2>Application queue</h2>

            <div className="actions">
              {statuses.map(s => (
                <button
                  key={s}
                  className="action"
                  aria-pressed={s === status}
                  disabled={disabled || (!queue && !error)}
                  onClick={() => changeQueue(s, 0)}
                >
                  {label(s)}
                  {s === status ? ' ✓' : ''}
                </button>
              ))}
            </div>

            <p>
              {label(status)} ·{' '}
              {total === undefined
                ? 'Count unavailable'
                : `${total} applications`}
            </p>

            {!queue ? (
              <p>Queue loading or unavailable. Refresh to retry.</p>
            ) : queue.content.length === 0 ? (
              <p>No applications in this queue.</p>
            ) : (
              queue.content.map(a => (
                <article
                  key={a.id}
                  style={{
                    width: '100%',
                    borderTop: '1px solid var(--line)',
                    paddingTop: 12,
                    overflowWrap: 'anywhere'
                  }}
                >
                  <h3>
                    {money(a.requestedAmount)} ·{' '}
                    {a.requestedTenureMonths} months
                  </h3>

                  <p>{a.purpose}</p>
                  <small>{a.id}</small>

                  <div className="actions">
                    <button
                      className="action"
                      disabled={disabled}
                      onClick={() => open(a.id)}
                    >
                      Open application <span>↗</span>
                    </button>
                  </div>
                </article>
              ))
            )}

            <div className="actions">
              <button
                className="action"
                disabled={disabled || page === 0}
                onClick={() => changeQueue(status, page - 1)}
              >
                Previous
              </button>

              <span>
                Page {page + 1}
                {pages > 0 ? ` of ${pages}` : ''}
              </span>

              <button
                className="action"
                disabled={disabled || page + 1 >= pages}
                onClick={() => changeQueue(status, page + 1)}
              >
                Next
              </button>
            </div>
          </Card>
        </div>
      )}

      <Card>
        <h2>
          {adminQueue ? 'Find application' : 'Application details'}
        </h2>

        {!detailMode && (
          <form
            style={formStyle}
            onSubmit={e => {
              e.preventDefault();
              open(id.trim());
            }}
          >
            <Field
              label="Application ID"
              required
              value={id}
              pattern={uuidPattern.source.slice(1, -1)}
              onChange={e => setId(e.target.value)}
            />

            <button className="action" disabled={disabled}>
              Find application
            </button>
          </form>
        )}

        {detailMode && !selected && (
          <p>
            {busy
              ? 'Loading application details...'
              : 'Application unavailable. Refresh to retry.'}
          </p>
        )}

        {selected && (
          <>
            <h3>{money(selected.requestedAmount)}</h3>

            <p>
              {selected.requestedTenureMonths} months ·{' '}
              {selected.purpose}
            </p>

            <strong>{label(selected.status)}</strong>

            <small style={{ overflowWrap: 'anywhere' }}>
              ID: {selected.id}
            </small>

            {selected.status === 'SUBMITTED' && (
              <button
                className="action"
                disabled={disabled}
                onClick={() => appAction('start-review')}
              >
                Start review <span>↗</span>
              </button>
            )}

            {selected.status === 'UNDER_REVIEW' && (
              <>
                <label className="field">
                  Decision reason

                  <textarea
                    rows={4}
                    maxLength={1000}
                    value={reason}
                    onChange={e => setReason(e.target.value)}
                    style={{
                      width: '100%',
                      padding: 12,
                      background: 'var(--surface)',
                      color: 'var(--fg)',
                      border: '1px solid var(--line)'
                    }}
                  />
                </label>

                <div className="actions">
                  <button
                    className="action"
                    disabled={disabled || !reason.trim()}
                    onClick={() => appAction('decision', 'APPROVED')}
                  >
                    Approve <span>↗</span>
                  </button>

                  <button
                    className="action"
                    disabled={disabled || !reason.trim()}
                    onClick={() => appAction('decision', 'REJECTED')}
                  >
                    Reject <span>↗</span>
                  </button>
                </div>
              </>
            )}
          </>
        )}
      </Card>

      <div id="offers">
        <Card>
          <h2>Offer management</h2>

          {selected?.status !== 'APPROVED' ? (
            <p>
              Open an approved application to manage its offers.
            </p>
          ) : (
            <>
              <form style={formStyle} onSubmit={createOffer}>
                <Field
                  label="Principal amount"
                  unit="₹"
                  required
                  inputMode="decimal"
                  value={principal}
                  onChange={e => setPrincipal(e.target.value)}
                />

                <Field
                  label="Annual interest rate"
                  unit="%"
                  unitAfter
                  required
                  inputMode="decimal"
                  value={rate}
                  onChange={e => setRate(e.target.value)}
                />

                <Field
                  label="Tenure"
                  unit="Months"
                  unitAfter
                  type="number"
                  min={1}
                  max={120}
                  required
                  value={tenure}
                  onChange={e => setTenure(e.target.value)}
                />

                <button
                  className="action"
                  disabled={disabled || offers === null}
                >
                  Create draft offer <span>↗</span>
                </button>
              </form>

              <h3>Offer versions</h3>

              {offers === null ? (
                <p>Offers unavailable. Refresh to retry.</p>
              ) : offers.length === 0 ? (
                <p>No offers yet.</p>
              ) : (
                offers.map(o => (
                  <article
                    key={o.id}
                    style={{
                      width: '100%',
                      borderTop: '1px solid var(--line)',
                      paddingTop: 12,
                      display: 'grid',
                      gap: 8,
                      overflowWrap: 'anywhere'
                    }}
                  >
                    <h3>
                      Version {o.version} · {label(o.status)}
                    </h3>

                    <p>
                      Principal: {money(o.principalAmount)} ·
                      Annual rate: {o.annualInterestRate}% ·
                      {o.tenureMonths} months
                    </p>

                    <p>Total interest: {money(o.totalInterest)}</p>

                    <p>
                      Total repayment: {money(o.totalRepayment)}
                    </p>

                    <small>
                      Deadline:{' '}
                      {o.expiresAt
                        ? new Date(o.expiresAt).toLocaleString('en-IN')
                        : 'Not recorded'}
                    </small>

                    <small>Offer ID: {o.id}</small>

                    <div className="actions">
                      {o.status === 'DRAFT' && (
                        <button
                          className="action"
                          disabled={disabled}
                          onClick={() => offerAction(o, 'issue')}
                        >
                          Issue offer <span>↗</span>
                        </button>
                      )}

                      {['DRAFT', 'ISSUED'].includes(o.status) && (
                        <button
                          className="action"
                          disabled={disabled}
                          onClick={() => offerAction(o, 'withdraw')}
                        >
                          Withdraw
                        </button>
                      )}

                      {o.status === 'ISSUED' && o.expiresAt && (
                        <button
                          className="action"
                          disabled={disabled}
                          onClick={() => offerAction(o, 'expire')}
                        >
                          Check and expire
                        </button>
                      )}
                    </div>

                    {o.status === 'ACCEPTED' && (
                      <DemoServicing
                        offerId={o.id}
                        applicationId={o.applicationId}
                        staff
                      />
                    )}
                  </article>
                ))
              )}
            </>
          )}
        </Card>
      </div>
    </>
  );
}