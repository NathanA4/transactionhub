// calls go from the Next server to the engine, the browser never hits the API directly
const ENGINE_URL = process.env.ENGINE_URL ?? "http://localhost:8080";

export type ApiErrorBody = { type: string; code?: string; message: string; param?: string };

export class ApiError extends Error {
  constructor(readonly status: number, readonly body: ApiErrorBody) {
    super(body.message);
  }
}

export async function engine<T>(path: string, init: { method?: string; body?: unknown; token?: string } = {}) {
  const response = await fetch(`${ENGINE_URL}${path}`, {
    method: init.method ?? "GET",
    headers: {
      "Content-Type": "application/json",
      ...(init.token && { Authorization: `Bearer ${init.token}` }),
    },
    body: init.body === undefined ? undefined : JSON.stringify(init.body),
    cache: "no-store",
  });
  const data = await response.json().catch(() => null);
  if (!response.ok) throw new ApiError(response.status, data?.error ?? { type: "api_error", message: "Something went wrong." });
  return data as T;
}
