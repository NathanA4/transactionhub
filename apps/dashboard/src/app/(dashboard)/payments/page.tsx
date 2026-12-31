import type { Metadata } from "next";
import { Placeholder } from "../placeholder";

export const metadata: Metadata = { title: "Payments" };

export default function PaymentsPage() {
  return <Placeholder title="Payments" note="Your payments will show up here." />;
}
