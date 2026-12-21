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
      <Link href="/operations/queue" className="action">
        ← Back to Application Queue
      </Link>

      <Operations key={id} applicationId={id} />
    </>
  );
}

export default function Page({ params }: Props) {
  return (
    <ProtectedWorkspace
      role="OPERATIONS"
      applicationDetails={
        <Suspense fallback={<p>Loading application...</p>}>
          <ApplicationContent params={params} />
        </Suspense>
      }
    />
  );
}