'use client';

import { useEffect, useState } from 'react';
import { Card, Notice } from './ui';

const metrics = [
  { status: 'SUBMITTED', label: 'Pending applications', color: '#D97706' },
  { status: 'UNDER_REVIEW', label: 'Under review', color: '#2563EB' },
  { status: 'APPROVED', label: 'Approved applications', color: '#16A34A' },
  { status: 'REJECTED', label: 'Rejected applications', color: '#DC2626' },
] as const;

type Metric = typeof metrics[number];

async function loadCount(status: Metric['status']): Promise<number> {
  const response = await fetch(
    `/api/staff/loan-applications?status=${status}&page=0&size=1`,
    { cache: 'no-store' }
  );

  if (!response.ok) {
    throw new Error('Unable to retrieve statistics.');
  }

  const data = await response.json();

  const count = data.totalElements ?? data.page?.totalElements;

  if (!Number.isSafeInteger(count) || count < 0) {
    throw new Error('Invalid statistics response.');
  }

  return count;
}

export default function AdminOverview() {
  const [counts, setCounts] = useState<(number | null)[]>([]);
  const [loading, setLoading] = useState(true);
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    let active = true;

    Promise.allSettled(
      metrics.map(metric => loadCount(metric.status))
    ).then(results => {
      if (!active) return;

      setCounts(
        results.map(result =>
          result.status === 'fulfilled' ? result.value : null
        )
      );

      setLoading(false);
    });

    return () => {
      active = false;
    };
  }, [refresh]);

  function reload() {
    setLoading(true);
    setRefresh(previous => previous + 1);
  }

  return (
    <section id="admin-overview" style={{ marginBottom: 28 }}>
      <div className="workspace-top">
        <h2>Portfolio overview</h2>

        <button
          className="action"
          onClick={reload}
          disabled={loading}
        >
          {loading ? 'Refreshing…' : 'Refresh statistics'}
        </button>
      </div>

      {!loading && counts.some(count => count === null) && (
        <Notice kind="error">
          Some statistics are unavailable. Please refresh.
        </Notice>
      )}

      <div className="cards">
        {metrics.map((metric, index) => (
          <Card key={metric.status}>
            <p>{metric.label}</p>

            <h2
              style={{
                color: metric.color,
                fontSize: '2.5rem',
                fontWeight: 600,
                margin: '12px 0',
              }}
            >
              {loading
                ? '—'
                : counts[index]?.toLocaleString('en-IN') ?? 'Unavailable'}
            </h2>

            <small>Loan applications</small>
          </Card>
        ))}
      </div>
    </section>
  );
}