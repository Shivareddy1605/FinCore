import { connection } from 'next/server';
import 'server-only';
import { cookies } from 'next/headers';
export const COOKIE = 'fincore_session';
export const backend = () => (process.env.FINCORE_API_URL || 'http://127.0.0.1:8080').replace(/\/$/, '');
export type Role = 'BORROWER' | 'OPERATIONS' | 'ADMIN';
export function claims(token: string): { sub: string; role: Role; exp: number } | null {
  try {
    const parts = token.split('.');
    if (parts.length !== 3) return null;
    const c = JSON.parse(Buffer.from(parts[1], 'base64url').toString('utf8'));
    if (typeof c.sub !== 'string' || !['BORROWER','OPERATIONS','ADMIN'].includes(c.role) || !Number.isFinite(c.exp) || c.exp <= Date.now()/1000) return null;
    return {sub:c.sub,role:c.role,exp:c.exp};
  } catch { return null; }
}
export const destination = (role: Role) => role === 'ADMIN' ? '/admin' : role === 'OPERATIONS' ? '/operations' : '/dashboard';
export async function session(): Promise<{state:'valid'; role:Role; userId:string} | {state:'invalid'|'unavailable'}> {
  await connection();
 const token=(await cookies()).get(COOKIE)?.value;
  const c = token ? claims(token) : null;
  if (!c) return {state:'invalid'};
  // Decoded claims are NOT trusted until the resource server validates the bearer token and role.
  try {
    const path = c.role === 'BORROWER' ? '/api/loan-applications' : '/api/operations/loan-applications/submitted?page=0&size=1';
    const res = await fetch(backend()+path,{headers:{Authorization:`Bearer ${token}`},cache:'no-store',signal:AbortSignal.timeout(10000),redirect:'error'});
    if (res.status===401 || res.status===403) return {state:'invalid'};
    if (!res.ok) return {state:'unavailable'};
    return {state:'valid',role:c.role,userId:c.sub};
  } catch { return {state:'unavailable'}; }
}

export function trustedOrigin(requestOrigin: string | null, fallbackOrigin: string): string | null {
  if (!requestOrigin) return null;
  const allowed = new Set([process.env.FINCORE_APP_ORIGIN || fallbackOrigin]);
  if (process.env.NODE_ENV === 'development') {
    allowed.add('http://localhost:3000');
    allowed.add('http://127.0.0.1:3000');
    for (const origin of (process.env.FINCORE_DEV_ORIGINS || '').split(',')) {
      if (origin.trim()) allowed.add(origin.trim());
    }
  }
  return allowed.has(requestOrigin) ? requestOrigin : null;
}
