import { Suspense, type ReactNode } from 'react';
import { redirect } from 'next/navigation';
import Link from 'next/link';
import { session, destination, type Role } from '@/lib/session';
import Workspace from './workspace';
import { LoadingTiles } from './ui';

type Props = {role: Role; applicationDetails?: ReactNode};

async function Verified({role, applicationDetails}: Props) {
  const result = await session();
  if (result.state === 'invalid') redirect('/login');
  if (result.state !== 'valid') return (
    <main className="workspace-main">
      <h1>Unable to verify your session</h1>
      <p>Please try again in a moment.</p>
      <Link className="action" href="/login">Return to sign in</Link>
    </main>
  );
  if (result.role !== role) redirect(destination(result.role));
  return <Workspace role={result.role} applicationDetails={applicationDetails} />;
}

export default function ProtectedWorkspace(props: Props) {
  return <Suspense fallback={<LoadingTiles />}><Verified {...props} /></Suspense>;
}
