// Thin fetch wrapper for /api/v1. Errors follow the API's { code, message } shape.

export class ApiError extends Error {
  constructor(public status: number, public code: string, message: string) {
    super(message);
  }
}

function csrfToken(): string | undefined {
  // Spring writes XSRF-TOKEN as a readable cookie; it must come back as a header.
  return document.cookie
    .split("; ")
    .find((c) => c.startsWith("XSRF-TOKEN="))
    ?.split("=")[1];
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const method = (init.method ?? "GET").toUpperCase();
  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  if (method !== "GET" && method !== "HEAD") {
    const token = csrfToken();
    if (token) headers.set("X-XSRF-TOKEN", decodeURIComponent(token));
  }
  const res = await fetch(`/api/v1${path}`, { ...init, method, headers, credentials: "same-origin" });
  if (!res.ok) {
    const body = await res.json().catch(() => ({}));
    throw new ApiError(res.status, body.code ?? `HTTP_${res.status}`, body.message ?? res.statusText);
  }
  return res.status === 204 ? (undefined as T) : res.json();
}

export interface Me {
  id: string;
  email: string;
  name: string | null;
  digestTime: string;
  timezone: string;
  autoCleanEnabled: boolean;
  account: { emailAddress: string; status: string; hasRefreshToken: boolean; lastSyncedAt: string | null } | null;
}

export interface EmailItem {
  id: string;
  fromEmail: string | null;
  fromName: string | null;
  subject: string | null;
  snippet: string | null;
  receivedAt: string;
  category: string | null;
  priority: number | null;
  priorityReason: string | null;
  needsAction: boolean;
  summary: string | null;
  /** False while the email waits for the AI; true once it was looked at (category may still be null). */
  sorted: boolean;
}

export const getMe = () => api<Me>("/me");
export const getEmails = () => api<EmailItem[]>("/emails");
export const logout = () => api<void>("/auth/logout", { method: "POST" });
export const SIGN_IN_URL = "/api/v1/auth/google/start";
