import { redirect } from "next/navigation";
import { Logo } from "@/components/brand/logo";
import { ApiError, engine } from "@/lib/api";
import { getToken } from "@/lib/session";
import { signOut } from "../(auth)/actions";
import { NavLink } from "./nav-link";

const NAV = [
  { href: "/payments", label: "Payments" },
  { href: "/ledger", label: "Ledger" },
  { href: "/settings", label: "Settings" },
];

export default async function DashboardLayout({ children }: { children: React.ReactNode }) {
  const token = await getToken();
  if (!token) redirect("/sign-in");
  const merchant = await engine<{ name: string }>("/v1/merchant", { token }).catch((e) => {
    if (e instanceof ApiError && e.status === 401) redirect("/session-expired");
    throw e;
  });

  return (
    <div className="flex min-h-dvh flex-col md:flex-row">
      <aside className="flex shrink-0 items-center gap-6 border-b border-border bg-surface px-4 py-3 md:block md:w-56 md:border-r md:border-b-0 md:py-5">
        <Logo />
        <nav className="flex gap-1 text-sm md:mt-8 md:block md:space-y-1">
          {NAV.map((item) => (
            <NavLink key={item.href} href={item.href}>
              {item.label}
            </NavLink>
          ))}
        </nav>
      </aside>
      <div className="flex flex-1 flex-col">
        <header className="flex h-14 items-center justify-between border-b border-border px-4 text-sm md:px-6">
          <span className="font-medium">{merchant.name}</span>
          <form action={signOut}>
            <button className="text-muted hover:text-foreground">Sign out</button>
          </form>
        </header>
        <main className="flex-1 px-4 py-8 md:px-6">{children}</main>
      </div>
    </div>
  );
}
