"use server";

import { redirect } from "next/navigation";
import { ApiError, engine } from "@/lib/api";
import { clearToken, getToken, saveToken } from "@/lib/session";

export type FormState = { error?: string; values?: Record<string, string> };

const read = (form: FormData) =>
  Object.fromEntries([...form.entries()].map(([k, v]) => [k, String(v).trim()]));

async function login(email: string, password: string) {
  const { token } = await engine<{ token: string }>("/v1/auth/login", { method: "POST", body: { email, password } });
  await saveToken(token);
}

export async function signIn(_: FormState, form: FormData): Promise<FormState> {
  const { email, password } = read(form);
  try {
    await login(email, password);
  } catch (e) {
    if (!(e instanceof ApiError)) throw e;
    return { error: e.status === 401 ? "That email and password don't match." : e.message, values: { email } };
  }
  redirect("/payments");
}

export async function signUp(_: FormState, form: FormData): Promise<FormState> {
  const { password, ...values } = read(form);
  try {
    await engine("/v1/merchants", { method: "POST", body: { ...values, password } });
    await login(values.email, password);
  } catch (e) {
    if (!(e instanceof ApiError)) throw e;
    return { error: e.message, values };
  }
  redirect("/payments");
}

export async function signOut() {
  const token = await getToken();
  // if the engine call fails the cookie still goes, the token just expires on its own
  if (token) await engine("/v1/auth/logout", { method: "POST", token }).catch(() => {});
  await clearToken();
  redirect("/sign-in");
}
