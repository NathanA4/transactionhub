import type { Metadata } from "next";
import Link from "next/link";
import { signUp } from "../actions";
import { AuthForm } from "../auth-form";

export const metadata: Metadata = { title: "Create account" };

// same list the engine supports
const CURRENCIES = ["CAD", "USD", "EUR", "GBP", "AUD", "JPY", "ETB"];

export default function SignUpPage() {
  return (
    <>
      <h1 className="mt-8 text-2xl font-semibold tracking-tight">Create a sandbox account</h1>
      <div className="mt-6 rounded-card border border-border bg-surface p-6">
        <AuthForm
          action={signUp}
          submit="Create account"
          fields={[
            { name: "business_name", label: "Business name", autoComplete: "organization" },
            { name: "default_currency", label: "Currency", options: CURRENCIES },
            { name: "full_name", label: "Your name", autoComplete: "name" },
            { name: "email", label: "Email", type: "email", autoComplete: "email" },
            { name: "password", label: "Password", type: "password", autoComplete: "new-password" },
          ]}
        />
      </div>
      <p className="mt-4 text-sm text-muted">
        Already have one?{" "}
        <Link href="/sign-in" className="font-medium text-foreground hover:underline">
          Sign in
        </Link>
      </p>
    </>
  );
}
