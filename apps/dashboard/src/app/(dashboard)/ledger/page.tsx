import type { Metadata } from "next";
import { Placeholder } from "../placeholder";

export const metadata: Metadata = { title: "Ledger" };

export default function LedgerPage() {
  return <Placeholder title="Ledger" note="Accounts and balances will show up here." />;
}
