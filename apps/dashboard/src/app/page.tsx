import Link from "next/link";
import { Logo } from "@/components/brand/logo";
import { getToken } from "@/lib/session";
import { signOut } from "./(auth)/actions";

const REPOSITORY_URL = "https://github.com/NathanA4/transactionhub";

const principles = [
  {
    title: "Idempotent by construction",
    body: "Retried requests return the original result. A payment is never charged twice, however many times a client retries.",
  },
  {
    title: "Balanced, append-only ledger",
    body: "Every movement is a double-entry journal entry that sums to zero. Corrections are compensating entries, never edits.",
  },
  {
    title: "Uncertain outcomes are resolved",
    body: "After a gateway timeout, the payment's status is queried before any further charge attempt. Failover never double-charges.",
  },
  {
    title: "Events you can trust",
    body: "A transactional outbox and idempotent consumers keep downstream state correct when Kafka redelivers.",
  },
];

export default async function Home() {
  const signedIn = Boolean(await getToken());

  return (
    <div className="flex min-h-dvh flex-col">
      <header className="border-b border-border">
        <div className="mx-auto flex h-14 max-w-5xl items-center justify-between px-6">
          <Logo />
          <nav className="flex items-center gap-5 text-sm text-muted">
            <a className="hover:text-foreground" href={`${REPOSITORY_URL}/tree/main/docs`}>
              Docs
            </a>
            <a className="hover:text-foreground" href={REPOSITORY_URL}>
              GitHub
            </a>
            {signedIn ? (
              <>
                <Link className="font-medium text-foreground hover:underline" href="/payments">
                  Dashboard
                </Link>
                <form action={signOut}>
                  <button className="hover:text-foreground">Sign out</button>
                </form>
              </>
            ) : (
              <Link className="font-medium text-foreground hover:underline" href="/sign-in">
                Sign in
              </Link>
            )}
          </nav>
        </div>
      </header>

      <main className="mx-auto w-full max-w-5xl flex-1 px-6">
        <section className="py-20 sm:py-28">
          <p className="inline-flex items-center gap-2 rounded-full border border-border bg-surface px-3 py-1 text-xs text-muted">
            <span className="size-1.5 rounded-full bg-accent" aria-hidden="true" />
            Sandbox · synthetic funds only
          </p>
          <h1 className="mt-6 max-w-2xl text-4xl font-semibold tracking-tight text-balance sm:text-5xl">
            Engineered for every transaction.
          </h1>
          <p className="mt-5 max-w-xl text-base leading-relaxed text-muted text-pretty">
            Payment processing infrastructure with idempotent transactions, double-entry accounting,
            intelligent gateway routing, and fault-tolerant event-driven architecture.
          </p>
          <div className="mt-8 flex flex-wrap gap-3">
            <a
              href={`${REPOSITORY_URL}/blob/main/docs/architecture/overview.md`}
              className="rounded-md bg-foreground px-4 py-2 text-sm font-medium text-background hover:opacity-90"
            >
              Read the architecture
            </a>
            <a
              href={REPOSITORY_URL}
              className="rounded-md border border-border bg-surface px-4 py-2 text-sm font-medium hover:bg-surface-muted"
            >
              View source
            </a>
          </div>
        </section>

        <section aria-labelledby="principles" className="border-t border-border py-14">
          <h2 id="principles" className="text-sm font-medium text-muted">
            Design principles
          </h2>
          <dl className="mt-6 grid gap-px overflow-hidden rounded-card border border-border bg-border sm:grid-cols-2">
            {principles.map((p) => (
              <div key={p.title} className="bg-surface p-5">
                <dt className="text-sm font-medium">{p.title}</dt>
                <dd className="mt-1.5 text-sm leading-relaxed text-muted">{p.body}</dd>
              </div>
            ))}
          </dl>
        </section>
      </main>

      <footer className="border-t border-border">
        <div className="mx-auto max-w-5xl px-6 py-6 text-xs text-muted">
          TransactionHub is a sandbox. It does not process real money, store real card data, or
          connect to banking networks.
        </div>
      </footer>
    </div>
  );
}
