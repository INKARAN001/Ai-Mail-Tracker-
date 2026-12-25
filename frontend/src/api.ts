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
  /** Daily digest in the Gmail inbox, at digestTime ("HH:mm:ss") in timezone. */
  digestEnabled: boolean;
  /** A "Try the demo" visitor: sample emails, no Gmail. */
  demo: boolean;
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
export const getDemoAvailability = () => api<{ enabled: boolean }>("/auth/demo");
export const startDemo = () => api<void>("/auth/demo", { method: "POST" });

// Application board

export type Stage = "APPLIED" | "ASSESSMENT" | "INTERVIEW" | "OFFER" | "REJECTED" | "NOT_DELIVERED" | "WITHDRAWN";

export interface DeadlineItem {
  id: string;
  title: string;
  dueAt: string;
  kind: "TEST" | "INTERVIEW" | "FORM";
}

export interface Card {
  id: string;
  company: string;
  role: string | null;
  stage: Stage;
  source: string | null;
  appliedAt: string | null;
  lastActivityAt: string | null;
  emailCount: number;
  nextDeadline: DeadlineItem | null;
}

export interface CardHistory {
  events: { fromStage: Stage | null; toStage: Stage; createdBy: "AI" | "RULE" | "USER"; at: string; emailId: string | null }[];
  emails: {
    id: string;
    fromName: string | null;
    fromEmail: string | null;
    subject: string | null;
    summary: string | null;
    category: string | null;
    receivedAt: string;
  }[];
  deadlines: DeadlineItem[];
}

const json = (body: unknown): RequestInit => ({
  body: JSON.stringify(body),
  headers: { "Content-Type": "application/json" },
});

export const getBoard = () => api<Card[]>("/processes?type=APPLICATION");
export const addCard = (body: { company: string; role?: string }) =>
  api<Card>("/processes", { method: "POST", ...json(body) });
export const updateCard = (
  id: string,
  body: { stage?: Stage; company?: string; role?: string; snoozeDays?: number },
) =>
  api<Card>(`/processes/${id}`, { method: "PATCH", ...json(body) });
export const getCardHistory = (id: string) => api<CardHistory>(`/processes/${id}/events`);

// Reminders

export interface AttentionItem {
  kind: "DEADLINE" | "BOUNCE" | "FOLLOW_UP";
  processId: string | null;
  deadlineId: string | null;
  company: string | null;
  role: string | null;
  title: string;
  /** When the deadline is due, or when the card last had news. */
  at: string | null;
}

export const getAttention = () => api<AttentionItem[]>("/attention");
export const markDeadlineDone = (id: string) =>
  api<void>(`/deadlines/${id}`, { method: "PATCH", ...json({ done: true }) });
export const updateSettings = (body: { digestEnabled?: boolean; digestTime?: string; timezone?: string }) =>
  api<Me>("/me/settings", { method: "PATCH", ...json(body) });

// Browser notifications

export const getPushKey = () => api<{ enabled: boolean; publicKey: string | null }>("/push/key");
export const subscribePush = (subscription: PushSubscriptionJSON) =>
  api<void>("/push/subscribe", { method: "POST", ...json(subscription) });
export const unsubscribePush = (endpoint: string) =>
  api<void>("/push/subscribe", { method: "DELETE", ...json({ endpoint }) });
