import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { getAttention, markDeadlineDone, updateCard, type AttentionItem } from "./api";

const HEADINGS = {
  DEADLINE: "Coming up",
  BOUNCE: "Not delivered",
  FOLLOW_UP: "No reply for 14 days",
} as const;

const formatDue = (iso: string) =>
  new Date(iso).toLocaleString(undefined, { weekday: "short", day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });

/** "Needs attention": the same list the daily digest sends, with buttons to clear each item. */
export default function Attention() {
  const attention = useQuery({ queryKey: ["attention"], queryFn: getAttention, refetchInterval: 60_000 });

  if (!attention.data || attention.data.length === 0) return null;

  return (
    <section className="mt-4 rounded-xl border border-amber-200 bg-amber-50 p-4" aria-labelledby="attention-heading">
      <h3 id="attention-heading" className="text-sm font-medium text-amber-900">
        Needs attention
      </h3>
      <ul className="mt-2 divide-y divide-amber-200">
        {attention.data.map((item) => (
          <Row key={`${item.kind}-${item.deadlineId ?? item.processId}`} item={item} />
        ))}
      </ul>
    </section>
  );
}

function Row({ item }: { item: AttentionItem }) {
  const qc = useQueryClient();
  const clear = useMutation({
    mutationFn: async () => {
      if (item.kind === "DEADLINE") await markDeadlineDone(item.deadlineId!);
      else await updateCard(item.processId!, { snoozeDays: item.kind === "BOUNCE" ? 30 : 7 });
    },
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ["attention"] });
      qc.invalidateQueries({ queryKey: ["processes"] });
    },
  });

  const action = { DEADLINE: "Done", BOUNCE: "Dismiss", FOLLOW_UP: "Snooze a week" }[item.kind];
  const detail =
    item.kind === "DEADLINE"
      ? [item.company, item.at && formatDue(item.at)].filter(Boolean).join(" · ")
      : item.kind === "BOUNCE"
        ? "Check the address and send it again."
        : [item.role, "A short, polite follow-up email can help."].filter(Boolean).join(" · ");

  return (
    <li className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
      <div>
        <span className="mr-2 rounded bg-amber-100 px-1.5 py-0.5 text-xs text-amber-900">{HEADINGS[item.kind]}</span>
        <span className="font-medium">{item.title}</span>
        <p className="text-xs text-slate-600">{detail}</p>
      </div>
      <div className="flex items-center gap-2">
        {clear.isError && <span className="text-xs text-red-600">Try again</span>}
        <button
          type="button"
          onClick={() => clear.mutate()}
          disabled={clear.isPending}
          className="rounded border border-amber-300 bg-white px-2 py-1 text-xs hover:bg-amber-100 disabled:opacity-50"
        >
          {action}
        </button>
      </div>
    </li>
  );
}
