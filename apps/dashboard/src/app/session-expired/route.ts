import { NextResponse } from "next/server";
import { clearToken } from "@/lib/session";

// server components can't delete cookies, so expired sessions come through here
export async function GET(request: Request) {
  await clearToken();
  return NextResponse.redirect(new URL("/sign-in", request.url));
}
