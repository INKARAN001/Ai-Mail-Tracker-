import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { ApiError, getMe, logout, SIGN_IN_URL, type Me } from "./api";

export default function App() {
  const me = useQuery({ queryKey: ["me"], queryFn: getMe });

  if (me.isPending) return <Centered>Loading…</Centered>;
  if (me.error instanceof ApiError && me.error.status === 401) return <SignIn />;
  if (me.isError) return <Centered>Could not reach the server. Is the API running?</Centered>;
  return <Home me={me.data} />;
}

function SignIn() {
  const failed = new URLSearchParams(window.location.search).has("login_error");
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
    </Centered>
  );
}

function Home({ me }: { me: Me }) {
  const qc = useQueryClient();
  const signOut = useMutation({
    mutationFn: logout,
    onSuccess: () => qc.resetQueries({ queryKey: ["me"] }),
  });
  const account = me.account;
  const connected = account?.status === "CONNECTED" && account.hasRefreshToken;

  return (
    <div className="mx-auto max-w-3xl p-6">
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

      <section className="mt-8 rounded-xl border border-slate-200 bg-white p-6">
        <p className="text-slate-600">Signed in as</p>
        <p className="text-lg font-medium">{me.name ?? me.email}</p>
        <p className="text-sm text-slate-500">{me.email}</p>

        <div className="mt-4 flex items-center gap-2 text-sm">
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
        </div>
      </section>

      <p className="mt-6 text-sm text-slate-500">
        Email sync starts in week 2. The smart inbox and application board will appear here.
      </p>
    </div>
  );
}

function Centered({ children }: { children: React.ReactNode }) {
  return <div className="flex min-h-screen flex-col items-center justify-center p-6">{children}</div>;
}
