import Link from 'next/link';
import CodeForm from '@/components/code-form';
import {Brand} from '@/components/ui';
export default function Page(){return <main className="access"><section className="stack card"><Brand/><h1>Recover your account</h1><CodeForm/><Link href="/login">Back to sign in</Link></section></main>}
