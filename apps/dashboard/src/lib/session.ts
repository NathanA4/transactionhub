import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { ApiError, engine } from "./api";

const COOKIE = "th_session";

export async function getToken() {
  return (await cookies()).get(COOKIE)?.value;
}

export async function saveToken(token: string) {
  // same 12 hours the engine gives the token
  (await cookies()).set(COOKIE, token, { httpOnly: true, sameSite: "lax", path: "/", maxAge: 12 * 60 * 60 });
}

export async function clearToken() {
  (await cookies()).delete(COOKIE);
}

// for pages, sends you to sign in if you aren't or your session ran out
export async function load<T>(path: string) {
  const token = await getToken();
  if (!token) redirect("/sign-in");
  return engine<T>(path, { token }).catch((e) => {
    if (e instanceof ApiError && e.status === 401) redirect("/session-expired");
    throw e;
  });
}
