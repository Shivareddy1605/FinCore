import { NextRequest, NextResponse } from 'next/server';
import { cookies } from 'next/headers';
import { backend, claims, COOKIE, trustedOrigin } from '@/lib/session';

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const reply = (message: string, status: number) =>
  NextResponse.json({ message }, { status, headers: { 'Cache-Control': 'no-store' } });

async function forward(req: NextRequest, { params }: { params: Promise<{ path: string[] }> }) {
  const { path: p } = await params;
  const m = req.method;
  const borrower = p.length === 2 && p[0] === 'borrower' && uuid.test(p[1]) && m === 'GET';
  const staff = p[0] === 'staff' && uuid.test(p[1] || '') && uuid.test(p[2] || '') &&
    ((p.length === 3 && m === 'GET') ||
      (p.length === 4 && p[3] === 'disburse' && m === 'POST') ||
      (p.length === 5 && p[3] === 'installments' && /^\d{1,3}$/.test(p[4]) &&
        Number(p[4]) >= 1 && Number(p[4]) <= 120 && m === 'POST'));

  if (!borrower && !staff) return reply('Not found.', 404);
  if (m === 'POST' && !trustedOrigin(req.headers.get('origin'), req.nextUrl.origin)) {
    return reply('Request origin rejected.', 403);
  }

  const token = (await cookies()).get(COOKIE)?.value;
  const c = token ? claims(token) : null;
  if (!token || !c) return reply('Sign in again.', 401);
  if ((borrower && c.role !== 'BORROWER') ||
      (staff && !['OPERATIONS', 'ADMIN'].includes(c.role))) {
    return reply('Access denied.', 403);
  }

  const path = borrower
    ? `/api/loan-offers/${p[1]}/demo-servicing`
    : `/api/operations/loan-applications/${p[1]}/offers/${p[2]}/demo-servicing` +
      (p.length > 3 ? '/' + p.slice(3).join('/') : '');

  try {
    const res = await fetch(backend() + path, {
      method: m,
      headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
      cache: 'no-store', redirect: 'error', signal: AbortSignal.timeout(12000),
    });

    if (!res.ok) {
      const messages: Record<number, string> = {
        400: 'Invalid servicing request.',
        401: 'Session expired. Sign in again.',
        403: 'Servicing access denied.',
        404: 'Accepted loan or installment not found.',
        409: 'Action conflicts with the current servicing state. Refresh and review.',
        429: 'Too many requests.',
      };
      return reply(messages[res.status] || 'Servicing service could not complete the request.',
        messages[res.status] ? res.status : 502);
    }

    return NextResponse.json(await res.json(), {
      status: res.status, headers: { 'Cache-Control': 'no-store' },
    });
  } catch {
    return reply('Servicing service unavailable. Refresh before retrying.', 503);
  }
}

export const GET = forward;
export const POST = forward;
