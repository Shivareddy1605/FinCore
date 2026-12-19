"use client";

import Link from 'next/link';
import { useRouter } from 'next/navigation';
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Brand, Notice, ThemeToggle } from './ui';
import Borrower from './borrower';
import Operations from './operations';
import type { Role } from '@/lib/session';
import AdminOverview from './admin-overview';

export default function Workspace({
  role,
  applicationDetails
}: {
  role: Role;
  applicationDetails?: ReactNode;
}) {
  const [collapsed, setCollapsed] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const drawer = useRef<HTMLDialogElement>(null);
  const router = useRouter();
  const borrower = role === 'BORROWER';

  const home = borrower
    ? '/dashboard'
    : role === 'ADMIN'
      ? '/admin'
      : '/operations';

  const links = borrower
    ? [
        ['◫', 'Overview', home],
        ['♙', 'Customer profile', '#profile'],
        ['＋', 'Apply for a loan', '#loan-form'],
        ['▤', 'Applications', '#applications'],
        ['◇', 'Loan offers', '#loan-offers'],
        ['↗', 'FutureLab', '/futurelab']
      ]
    : [
        ['◫', 'Overview', home],
        ['▤', 'Application queue', applicationDetails ? `${home}#queue` : '#queue'],
        ['◇', 'Offer management', '#offers']
      ];

  function closeDrawer() {
    drawer.current?.close();
  }

  useEffect(() => {
    const media = window.matchMedia('(min-width: 901px)');

    const closeOnDesktop = () => {
      if (media.matches) drawer.current?.close();
    };

    media.addEventListener('change', closeOnDesktop);

    return () =>
      media.removeEventListener('change', closeOnDesktop);
  }, []);

  async function logout() {
    if (busy) return;

    setBusy(true);
    setError('');
    closeDrawer();

    try {
      const res = await fetch('/api/auth/logout', {
        method: 'POST'
      });

      if (!res.ok) throw new Error();

      router.replace('/login');
      router.refresh();
    } catch {
      setError('Unable to sign out. Please retry.');
      setBusy(false);
    }
  }

  function navigation() {
    return (
      <>
        <nav aria-label="Workspace navigation">
          {links.map(([symbol, label, href]) =>
            href.startsWith('#') ? (
              <a
                key={href}
                href={href}
                aria-label={label}
                title={label}
                onClick={closeDrawer}
              >
                <span aria-hidden="true">{symbol}</span>
                <span className="sidebar-label">{label}</span>
              </a>
            ) : (
              <Link
                key={href}
                href={href}
                aria-label={label}
                title={label}
                aria-current={
                  href === home && !applicationDetails
                    ? 'page'
                    : undefined
                }
                onClick={closeDrawer}
              >
                <span aria-hidden="true">{symbol}</span>
                <span className="sidebar-label">{label}</span>
              </Link>
            )
          )}

          {(borrower
            ? ['Documents', 'Settings']
            : ['Settings']
          ).map(label => (
            <span className="disabled-link" key={label}>
              <span aria-hidden="true">▤</span>
              <span className="sidebar-label">
                {label} · planned
              </span>
            </span>
          ))}
        </nav>

        <Link
          href="/support"
          onClick={closeDrawer}
          className="workspace-nav-action"
          aria-label="Help"
          title="Help"
        >
          <span aria-hidden="true">?</span>
          <span className="sidebar-label">Help</span>
        </Link>

        <button
          className="workspace-nav-action"
          onClick={logout}
          disabled={busy}
          aria-label="Sign out"
          title="Sign out"
        >
          <span aria-hidden="true">↪</span>
          <span className="sidebar-label">
            {busy ? 'Signing out…' : 'Sign out'}
          </span>
        </button>
      </>
    );
  }

  return (
    <div className={`workspace ${collapsed ? 'collapsed' : ''}`}>

      <aside className="sidebar">
        <Brand />

        <button
          className="sidebar-collapse"
          onClick={() => setCollapsed(!collapsed)}
          aria-label={
            collapsed ? 'Expand sidebar' : 'Collapse sidebar'
          }
          aria-expanded={!collapsed}
        >
          {collapsed ? '›' : '‹'}
        </button>

        {navigation()}
      </aside>

      <header className="workspace-mobile-bar">
        <Brand />

        <button
          className="action"
          aria-haspopup="dialog"
          aria-controls="workspace-drawer"
          onClick={() => drawer.current?.showModal()}
        >
          Menu <span aria-hidden="true">☰</span>
        </button>
      </header>

      <dialog
        ref={drawer}
        id="workspace-drawer"
        className="workspace-drawer"
        aria-label="Workspace menu"
        onClick={e => {
          if (e.target === e.currentTarget) closeDrawer();
        }}
      >
        <div className="workspace-drawer-content">

          <div className="workspace-top">
            <Brand />

            <button
              className="action"
              onClick={closeDrawer}
              aria-label="Close menu"
            >
              Close
            </button>
          </div>

          {navigation()}
        </div>
      </dialog>

      <main className="workspace-main rise">

        <div className="workspace-top">
          <p className="eyebrow">{role} WORKSPACE</p>
          <ThemeToggle />
        </div>

        <h1 className="editorial">
          {borrower
            ? 'Your financial overview.'
            : applicationDetails
              ? 'Application details.'
              : role === 'ADMIN'
                ? 'Administration.'
                : 'Operations workspace.'}
        </h1>

        <Notice kind="success">
          Signed in. Your session was verified by FinCore.
        </Notice>

        {error && <Notice kind="error">{error}</Notice>}

        {borrower ? (
          <Borrower />
        ) : applicationDetails ? (
          applicationDetails
        ) : (
          <>
            {role === 'ADMIN' && <AdminOverview />}
            <Operations />
          </>
        )}

      </main>
    </div>
  );
}