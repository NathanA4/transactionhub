import type { Metadata } from "next";
import { Placeholder } from "../placeholder";

export const metadata: Metadata = { title: "Settings" };

export default function SettingsPage() {
  return <Placeholder title="Settings" note="Business details and your team will show up here." />;
}
