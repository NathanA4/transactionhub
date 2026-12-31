import type { Metadata } from "next";
import Link from "next/link";
import { signIn } from "../actions";
import { AuthForm } from "../auth-form";

export const metadata: Metadata = { title: "Sign in" };

export default function SignInPage() {
  return (
    <>
      <h1 className="mt-8 text-2xl font-semibold tracking-tight">Sign in to your dashboard</h1>
      <div className="mt-6 rounded-card border border-border bg-surface p-6">
        <AuthForm
          action={signIn}
          submit="Sign in"
          fields={[
            { name: "email", label: "Email", type: "email", autoComplete: "email" },
            { name: "password", label: "Password", type: "password", autoComplete: "current-password" },
          ]}
        />
      </div>
      <p className="mt-4 text-sm text-muted">
        New here?{" "}
        <Link href="/sign-up" className="font-medium text-foreground hover:underline">
          Create an account
        </Link>
      </p>
    </>
  );
}
