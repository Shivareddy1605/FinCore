import ProtectedWorkspace from "@/components/protected-workspace";
import Operations from "@/components/operations";
import Link from "next/link";
import { Suspense } from "react";

type Props = {
  params: Promise<{ id: string }>;
};

async function ApplicationContent({ params }: Props) {
  const { id } = await params;

  return (
    <>
      <Link href="/admin/queue" className="action">
        ← Back to Application Queue
      </Link>

      <Operations key={id} applicationId={id} />
    </>
  );
}

export default function Page({ params }: Props) {
  return (
    <ProtectedWorkspace
      role="ADMIN"
      applicationDetails={
        <Suspense fallback={<p>Loading application...</p>}>
          <ApplicationContent params={params} />
        </Suspense>
      }
    />
  );
}