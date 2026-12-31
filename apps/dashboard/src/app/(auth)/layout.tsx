import { redirect } from "next/navigation";
import { Logo } from "@/components/brand/logo";
import { getToken } from "@/lib/session";

export default async function AuthLayout({ children }: { children: React.ReactNode }) {
  if (await getToken()) redirect("/payments");

  return (
    <main className="flex min-h-dvh items-center justify-center px-6 py-12">
      <div className="w-full max-w-sm">
        <Logo />
        {children}
        <p className="mt-6 text-xs text-muted">Sandbox only. Everything here uses test data.</p>
      </div>
    </main>
  );
}
