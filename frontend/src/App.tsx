import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState } from "react";
import Board from "./Board";
import Settings from "./Settings";
import {
  ApiError,
  getDemoAvailability,
  getEmails,
  getMe,
  logout,
  SIGN_IN_URL,
  startDemo,
  type EmailItem,
  type Me,
} from "./api";

export default function App() {
  const me = useQuery({ queryKey: ["me"], queryFn: getMe });

  if (me.isPending) return <Centered>Loading…</Centered>;
  if (me.error instanceof ApiError && me.error.status === 401) return <SignIn />;
  if (me.isError) return <Centered>Could not reach the server. Is the API running?</Centered>;
  return <Home me={me.data} />;
}

function SignIn() {
  const failed = new URLSearchParams(window.location.search).has("login_error");
  const qc = useQueryClient();
  const demo = useQuery({ queryKey: ["demo"], queryFn: getDemoAvailability, retry: false });
  const tryDemo = useMutation({
    mutationFn: startDemo,
    onSuccess: () => qc.invalidateQueries({ queryKey: ["me"] }),
  });
  return (
    <Centered>
      <h1>
        <img src="/logo.svg" alt="Ai Mail Tracker" className="h-40 w-auto" />
      </h1>
      <p className="mt-2 max-w-sm text-center text-slate-600">
        Your inbox turned into a job-search tracker. Never miss a reply, a deadline or a bounced application.
      </p>
      {failed && <p className="mt-4 text-sm text-red-600">Sign-in did not finish. Please try again.</p>}
      {/* A full page navigation, not fetch: Google's consent screen must load in the window. */}
      <a
        href={SIGN_IN_URL}
        className="mt-6 rounded-lg bg-slate-900 px-5 py-2.5 font-medium text-white hover:bg-slate-700"
      >
        Sign in with Google
      </a>
      <p className="mt-3 max-w-sm text-center text-xs text-slate-500">
        Ai Mail Tracker asks for permission to read and label your Gmail. It stores summaries, never full emails.
      </p>
      {demo.data?.enabled && (
        <div className="mt-8 flex flex-col items-center border-t border-slate-200 pt-6">
          <button
            type="button"
            onClick={() => tryDemo.mutate()}
            disabled={tryDemo.isPending}
            className="rounded-lg border border-slate-300 bg-white px-5 py-2.5 font-medium hover:bg-slate-50 disabled:opacity-50"
          >
            {tryDemo.isPending ? "Setting up the demo…" : "Try the demo"}
          </button>
          <p className="mt-2 max-w-sm text-center text-xs text-slate-500">
            No Google account needed. You get a sample inbox of made-up emails, deleted after a day.
          </p>
          {tryDemo.isError && (
            <p className="mt-2 text-sm text-red-600" role="alert">
              {tryDemo.error instanceof ApiError ? tryDemo.error.message : "Could not start the demo."}
            </p>
          )}
        </div>
      )}
    </Centered>
  );
}

function Home({ me }: { me: Me }) {
  const qc = useQueryClient();
  const signOut = useMutation({
    mutationFn: logout,
    onSuccess: () => qc.resetQueries({ queryKey: ["me"] }),
  });
  const [tab, setTab] = useState<"board" | "inbox" | "settings">("board");
  const account = me.account;
  const connected = account?.status === "CONNECTED" && account.hasRefreshToken;

  return (
    <div className="mx-auto max-w-6xl p-6">
      <header className="flex items-center justify-between">
        <h1>
          <img src="/logo-horizontal.svg" alt="Ai Mail Tracker" className="h-9 w-auto" />
        </h1>
        <button
          onClick={() => signOut.mutate()}
          disabled={signOut.isPending}
          className="text-sm text-slate-600 hover:text-slate-900"
        >
          Sign out
        </button>
      </header>

      <section className="mt-6 flex flex-wrap items-center justify-between gap-2 rounded-xl border border-slate-200 bg-white px-5 py-3">
        {me.demo ? (
          <p className="text-sm">
            <span className="font-medium">Demo account.</span>{" "}
            <span className="text-slate-600">
              These are made-up emails, already sorted. Move cards around freely: this copy is yours and is deleted
              after a day.
            </span>
          </p>
        ) : (
          <>
            <p className="text-sm">
              <span className="font-medium">{me.name ?? me.email}</span>{" "}
              <span className="text-slate-500">{me.email}</span>
            </p>
            <p className="flex items-center gap-2 text-sm">
              <span className={`h-2.5 w-2.5 rounded-full ${connected ? "bg-green-500" : "bg-amber-500"}`} />
              {connected ? (
                <span>Gmail connected: {account!.emailAddress}</span>
              ) : (
                <span>
                  Gmail needs to be reconnected.{" "}
                  <a href={`${SIGN_IN_URL}?consent=true`} className="underline">
                    Reconnect
                  </a>
                </span>
              )}
            </p>
          </>
        )}
      </section>

      <nav className="mt-6 flex gap-1 border-b border-slate-200" aria-label="Views">
        {(["board", "inbox", "settings"] as const).map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => setTab(t)}
            aria-current={tab === t ? "page" : undefined}
            className={`-mb-px border-b-2 px-3 py-2 text-sm font-medium ${
              tab === t ? "border-slate-900 text-slate-900" : "border-transparent text-slate-500 hover:text-slate-800"
            }`}
          >
            {{ board: "Applications", inbox: "Inbox", settings: "Settings" }[t]}
          </button>
        ))}
      </nav>

      {tab === "board" && <Board />}
      {tab === "inbox" && (connected || me.demo) && <Inbox lastSyncedAt={account?.lastSyncedAt ?? null} />}
      {tab === "settings" && <Settings me={me} />}
    </div>
  );
}

function Centered({ children }: { children: React.ReactNode }) {
  return <div className="flex min-h-screen flex-col items-center justify-center p-6">{children}</div>;
}

function Inbox({ lastSyncedAt }: { lastSyncedAt: string | null }) {
  // The worker checks Gmail every few minutes; refetch so new mail shows up without a reload.
  const emails = useQuery({ queryKey: ["emails"], queryFn: getEmails, refetchInterval: 60_000 });

  return (
    <section className="mt-6 max-w-3xl">
      <div className="flex items-baseline justify-between">
        <h2 className="text-lg font-medium">Recent email</h2>
        <span className="text-xs text-slate-500">
          {lastSyncedAt ? `Last checked ${new Date(lastSyncedAt).toLocaleString()}` : "First sync in progress…"}
        </span>
      </div>
      {emails.isPending && <p className="mt-4 text-sm text-slate-500">Loading…</p>}
      {emails.isError && <p className="mt-4 text-sm text-red-600">Could not load emails.</p>}
      {emails.data?.length === 0 && (
        <p className="mt-4 text-sm text-slate-500">
          No emails yet. The first sync reads the last 30 days and can take a few minutes.
        </p>
      )}
      {emails.data && emails.data.length > 0 && (
        <ul className="mt-3 divide-y divide-slate-200 rounded-xl border border-slate-200 bg-white">
          {emails.data.map((e) => (
            <EmailRow key={e.id} email={e} />
          ))}
        </ul>
      )}
    </section>
  );
}

const CATEGORY_LABELS: Record<string, string> = {
  APPLICATION: "Application",
  JOB_ALERT: "Job alert",
  PERSON: "Person",
  NOTIFICATION: "Notification",
  ORDER: "Order",
  CODE_SECURITY: "Code or security",
  PROMOTION: "Promotion",
  BOUNCE: "Not delivered",
  OTHER: "Other",
};

// 5 = act today ... 1 = noise. Colour plus a text label, so it does not rely on colour alone.
const PRIORITY_STYLES: Record<number, string> = {
  5: "bg-red-500",
  4: "bg-amber-500",
  3: "bg-sky-500",
  2: "bg-slate-400",
  1: "bg-slate-300",
};

function EmailRow({ email }: { email: EmailItem }) {
  const label = email.category ? (CATEGORY_LABELS[email.category] ?? email.category) : null;
  return (
    <li className="px-4 py-3">
      <div className="flex items-baseline justify-between gap-4">
        <span className="flex min-w-0 items-baseline gap-2">
          {email.priority !== null && (
            <span
              className={`h-2 w-2 shrink-0 self-center rounded-full ${PRIORITY_STYLES[email.priority] ?? "bg-slate-300"}`}
              title={`Priority ${email.priority} of 5${email.priorityReason ? `: ${email.priorityReason}` : ""}`}
              aria-label={`Priority ${email.priority} of 5`}
            />
          )}
          <span className="truncate font-medium">{email.fromName ?? email.fromEmail ?? "Unknown sender"}</span>
        </span>
        <time className="shrink-0 text-xs text-slate-500" dateTime={email.receivedAt}>
          {new Date(email.receivedAt).toLocaleDateString()}
        </time>
      </div>
      <p className="truncate text-sm">{email.subject || "(no subject)"}</p>
      <p className="truncate text-sm text-slate-500">{email.summary ?? email.snippet}</p>
      <div className="mt-1 flex flex-wrap gap-2 text-xs">
        {label && <span className="rounded bg-slate-100 px-1.5 py-0.5 text-slate-700">{label}</span>}
        {email.needsAction && <span className="rounded bg-red-50 px-1.5 py-0.5 text-red-700">Needs action</span>}
        {!email.sorted && <span className="text-slate-400">Waiting to be sorted</span>}
        {email.sorted && !label && <span className="text-slate-400">Not sorted automatically</span>}
      </div>
    </li>
  );
}
