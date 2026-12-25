import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import { ApiError, updateSettings, type Me } from "./api";
import Notifications from "./Notifications";

// Every IANA zone the browser knows, for the timezone picker.
const ZONES: string[] = typeof Intl.supportedValuesOf === "function" ? Intl.supportedValuesOf("timeZone") : [];

export default function Settings({ me }: { me: Me }) {
  const qc = useQueryClient();
  const [enabled, setEnabled] = useState(me.digestEnabled);
  const [time, setTime] = useState(me.digestTime.slice(0, 5));
  const [zone, setZone] = useState(me.timezone);
  const save = useMutation({
    mutationFn: () => updateSettings({ digestEnabled: enabled, digestTime: time, timezone: zone }),
    onSuccess: (updated) => qc.setQueryData(["me"], updated),
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    save.mutate();
  };

  return (
    <section className="mt-6 max-w-xl">
      <h2 className="text-lg font-medium">Daily digest</h2>
      <p className="mt-1 text-sm text-slate-600">
        Once a day, Ai Mail Tracker puts an email in your Gmail inbox listing deadlines in the next two days,
        applications that bounced, and applications with no reply for 14 days. Nothing is sent on days when nothing
        needs attention.
      </p>
      {me.demo && (
        <p className="mt-2 text-sm text-amber-800">
          The demo account has no Gmail inbox, so it never gets a digest. The same list shows as "Needs attention" on
          the Applications tab.
        </p>
      )}
      <form onSubmit={submit} className="mt-4 space-y-4 rounded-xl border border-slate-200 bg-white p-5 text-sm">
        <label className="flex items-center gap-2">
          <input type="checkbox" checked={enabled} onChange={(e) => setEnabled(e.target.checked)} />
          Send me the daily digest
        </label>
        <label className="flex flex-col gap-1">
          <span className="text-slate-600">Time</span>
          <input
            type="time"
            value={time}
            onChange={(e) => setTime(e.target.value)}
            required
            className="w-32 rounded border border-slate-300 px-2 py-1"
          />
        </label>
        <label className="flex flex-col gap-1">
          <span className="text-slate-600">Timezone</span>
          <input
            list="timezones"
            value={zone}
            onChange={(e) => setZone(e.target.value)}
            required
            className="w-64 rounded border border-slate-300 px-2 py-1"
          />
          <datalist id="timezones">
            {ZONES.map((z) => (
              <option key={z} value={z} />
            ))}
          </datalist>
        </label>
        <div className="flex items-center gap-3">
          <button
            type="submit"
            disabled={save.isPending}
            className="rounded bg-slate-900 px-3 py-1.5 font-medium text-white hover:bg-slate-700 disabled:opacity-50"
          >
            Save
          </button>
          {save.isSuccess && <span className="text-green-700">Saved</span>}
          {save.isError && (
            <span className="text-red-600" role="alert">
              {save.error instanceof ApiError ? save.error.message : "Could not save."}
            </span>
          )}
        </div>
      </form>
      <Notifications demo={me.demo} />
    </section>
  );
}
