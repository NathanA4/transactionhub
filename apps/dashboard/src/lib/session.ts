import { cookies } from "next/headers";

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
