import Link from "next/link";
import { redirect } from "next/navigation";
import { Logo } from "@/components/brand/logo";
import { getToken } from "@/lib/session";
import { signOut } from "../(auth)/actions";

const NAV = [
  { href: "/payments", label: "Payments" },
  { href: "/ledger", label: "Ledger" },
  { href: "/settings", label: "Settings" },
];

export default async function DashboardLayout({ children }: { children: React.ReactNode }) {
  if (!(await getToken())) redirect("/sign-in");

  return (
    <div className="flex min-h-dvh">
      <aside className="w-56 shrink-0 border-r border-border bg-surface px-4 py-5">
        <Logo />
        <nav className="mt-8 space-y-1 text-sm">
          {NAV.map((item) => (
            <Link key={item.href} href={item.href} className="block rounded-md px-3 py-2 text-muted hover:bg-surface-muted hover:text-foreground">
              {item.label}
            </Link>
          ))}
        </nav>
      </aside>
      <div className="flex flex-1 flex-col">
        <header className="flex h-14 items-center justify-end border-b border-border px-6 text-sm">
          <form action={signOut}>
            <button className="text-muted hover:text-foreground">Sign out</button>
          </form>
        </header>
        <main className="flex-1 px-6 py-8">{children}</main>
      </div>
    </div>
  );
}
