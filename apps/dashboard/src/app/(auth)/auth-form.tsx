"use client";

import { useActionState } from "react";
import type { FormState } from "./actions";

type Field = { name: string; label: string; type?: string; autoComplete?: string; options?: string[] };

export function AuthForm({
  action,
  fields,
  submit,
}: {
  action: (state: FormState, form: FormData) => Promise<FormState>;
  fields: Field[];
  submit: string;
}) {
  const [state, run, pending] = useActionState(action, {});
  const input =
    "mt-1.5 w-full rounded-md border border-border bg-surface px-3 py-2 text-sm outline-none focus:border-accent focus:ring-2 focus:ring-accent/20";

  return (
    <form action={run} className="space-y-4">
      {state.error && (
        <p role="alert" className="rounded-md border border-danger/30 bg-danger/5 px-3 py-2 text-sm text-danger">
          {state.error}
        </p>
      )}
      {fields.map((f) => (
        <label key={f.name} className="block">
          <span className="text-sm font-medium">{f.label}</span>
          {f.options ? (
            <select name={f.name} defaultValue={state.values?.[f.name]} className={input}>
              {f.options.map((o) => (
                <option key={o}>{o}</option>
              ))}
            </select>
          ) : (
            <input
              name={f.name}
              type={f.type ?? "text"}
              autoComplete={f.autoComplete}
              required
              defaultValue={f.type === "password" ? undefined : state.values?.[f.name]}
              className={input}
            />
          )}
        </label>
      ))}
      <button
        disabled={pending}
        className="w-full rounded-md bg-foreground px-4 py-2 text-sm font-medium text-background hover:opacity-90 disabled:opacity-60"
      >
        {pending ? "One sec…" : submit}
      </button>
    </form>
  );
}
