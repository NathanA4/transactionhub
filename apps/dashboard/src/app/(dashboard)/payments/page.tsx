import type { Metadata } from "next";
import Link from "next/link";
import { dateTime, money } from "@/lib/format";
import { load } from "@/lib/session";
import { type PaymentStatus, StatusBadge } from "./status-badge";

export const metadata: Metadata = { title: "Payments" };

type Payment = {
  id: string;
  amount: number;
  currency: string;
  status: PaymentStatus;
  description: string | null;
  amount_refunded: number;
  created_at: string;
};

export default async function PaymentsPage({ searchParams }: { searchParams: Promise<{ after?: string }> }) {
  const { after } = await searchParams;
  const query = new URLSearchParams({ limit: "20", ...(after && { starting_after: after }) });
  const { data, has_more } = await load<{ data: Payment[]; has_more: boolean }>(`/v1/payment-intents?${query}`);

  return (
    <>
      <h1 className="text-xl font-semibold tracking-tight">Payments</h1>
      {data.length === 0 ? (
        <p className="mt-2 text-sm text-muted">{after ? "No more payments." : "No payments yet."}</p>
      ) : (
        <div className="mt-6 overflow-x-auto rounded-card border border-border bg-surface">
          <table className="w-full text-left text-sm whitespace-nowrap">
            <thead className="border-b border-border text-muted">
              <tr>
                <th className="px-4 py-3 text-right font-medium">Amount</th>
                <th className="px-4 py-3 font-medium">Status</th>
                <th className="px-4 py-3 font-medium">Description</th>
                <th className="px-4 py-3 font-medium">Created (UTC)</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-border">
              {data.map((p) => (
                <tr key={p.id}>
                  <td className="tabular px-4 py-3 text-right font-medium">{money(p.amount, p.currency)}</td>
                  <td className="px-4 py-3">
                    <StatusBadge status={p.status} />
                    {p.amount_refunded > 0 && (
                      <span className="ml-2 text-xs text-muted">{money(p.amount_refunded, p.currency)} refunded</span>
                    )}
                  </td>
                  <td className="max-w-xs truncate px-4 py-3">{p.description ?? <span className="text-muted">None</span>}</td>
                  <td className="tabular px-4 py-3 text-muted">{dateTime(p.created_at)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <div className="mt-4 flex gap-4 text-sm">
        {after && <Link href="/payments" className="text-accent hover:underline">Back to newest</Link>}
        {has_more && <Link href={`/payments?after=${data[data.length - 1].id}`} className="text-accent hover:underline">Older</Link>}
      </div>
    </>
  );
}
