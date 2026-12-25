import { useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { ApiError, getPushKey, subscribePush, unsubscribePush } from "./api";

type State = "checking" | "unsupported" | "blocked" | "off" | "on";

const supported = () => "serviceWorker" in navigator && "PushManager" in window && "Notification" in window;

/** The server's public key arrives as base64url; the Push API wants the raw bytes. */
function keyBytes(base64url: string): Uint8Array<ArrayBuffer> {
  const base64 = (base64url + "=".repeat((4 - (base64url.length % 4)) % 4)).replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(base64);
  const bytes = new Uint8Array(new ArrayBuffer(raw.length));
  for (let i = 0; i < raw.length; i++) bytes[i] = raw.charCodeAt(i);
  return bytes;
}

async function currentSubscription() {
  const registration = await navigator.serviceWorker.getRegistration("/");
  return registration ? registration.pushManager.getSubscription() : null;
}

/** "Notifications on this device": one switch per browser, since each browser subscribes separately. */
export default function Notifications({ demo }: { demo: boolean }) {
  const key = useQuery({ queryKey: ["push-key"], queryFn: getPushKey });
  const [state, setState] = useState<State>(() =>
    !supported() ? "unsupported" : Notification.permission === "denied" ? "blocked" : "checking",
  );
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Is this browser already subscribed? Only the Push API knows, and it answers asynchronously.
  useEffect(() => {
    if (state !== "checking") return;
    currentSubscription().then(
      (s) => setState(s ? "on" : "off"),
      () => setState("off"),
    );
  }, [state]);

  const turnOn = async () => {
    setBusy(true);
    setError(null);
    try {
      const permission = await Notification.requestPermission();
      if (permission !== "granted") {
        setState(permission === "denied" ? "blocked" : "off");
        return;
      }
      const registration = await navigator.serviceWorker.register("/sw.js", { scope: "/" });
      await navigator.serviceWorker.ready;
      const subscription = await registration.pushManager.subscribe({
        userVisibleOnly: true,
        applicationServerKey: keyBytes(key.data!.publicKey!),
      });
      await subscribePush(subscription.toJSON());
      setState("on");
    } catch (e) {
      setError(e instanceof ApiError ? e.message : "Could not turn on notifications in this browser.");
    } finally {
      setBusy(false);
    }
  };

  const turnOff = async () => {
    setBusy(true);
    setError(null);
    try {
      const subscription = await currentSubscription();
      if (subscription) {
        await unsubscribePush(subscription.endpoint);
        await subscription.unsubscribe();
      }
      setState("off");
    } catch {
      setError("Could not turn off notifications. Try again.");
    } finally {
      setBusy(false);
    }
  };

  let content: React.ReactNode;
  if (demo) {
    content = <p className="text-slate-600">The demo account can't get notifications.</p>;
  } else if (key.data && !key.data.enabled) {
    content = <p className="text-slate-600">Notifications are not set up on this server yet.</p>;
  } else if (state === "unsupported") {
    content = (
      <p className="text-slate-600">
        This browser can't show notifications. On an iPhone or iPad, add the app to your Home Screen first.
      </p>
    );
  } else if (state === "blocked") {
    content = (
      <p className="text-slate-600">
        Notifications are blocked for this site. Allow them in your browser&apos;s site settings, then reload.
      </p>
    );
  } else {
    content = (
      <div className="flex items-center gap-3">
        <span>{state === "on" ? "On for this browser." : "Off for this browser."}</span>
        <button
          type="button"
          onClick={state === "on" ? turnOff : turnOn}
          disabled={busy || state === "checking" || !key.data}
          className="rounded border border-slate-300 bg-white px-3 py-1.5 font-medium hover:bg-slate-50 disabled:opacity-50"
        >
          {state === "on" ? "Turn off" : "Turn on notifications"}
        </button>
      </div>
    );
  }

  return (
    <section className="mt-8">
      <h2 className="text-lg font-medium">Notifications on this device</h2>
      <p className="mt-1 text-sm text-slate-600">
        A notification when something new needs attention: a test or interview in the next two days, a bounced
        application, or 14 days with no reply. Never between 21:00 and 08:00.
      </p>
      <div className="mt-3 rounded-xl border border-slate-200 bg-white p-5 text-sm">
        {content}
        {error && (
          <p className="mt-2 text-red-600" role="alert">
            {error}
          </p>
        )}
      </div>
    </section>
  );
}
