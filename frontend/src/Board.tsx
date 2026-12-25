import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useState, type FormEvent } from "react";
import Attention from "./Attention";
import { addCard, ApiError, getBoard, getCardHistory, updateCard, type Card, type Stage } from "./api";

const COLUMNS: { stage: Stage; label: string; always: boolean }[] = [
  { stage: "APPLIED", label: "Applied", always: true },
  { stage: "ASSESSMENT", label: "Assessment", always: true },
  { stage: "INTERVIEW", label: "Interview", always: true },
  { stage: "OFFER", label: "Offer", always: true },
  { stage: "REJECTED", label: "Rejected", always: true },
  // Shown only when a card is there, to keep the board narrow.
  { stage: "NOT_DELIVERED", label: "Not delivered", always: false },
  { stage: "WITHDRAWN", label: "Withdrawn", always: false },
];

const STAGE_LABELS = Object.fromEntries(COLUMNS.map((c) => [c.stage, c.label])) as Record<Stage, string>;

const KIND_LABELS = { TEST: "Test", INTERVIEW: "Interview", FORM: "Form" } as const;

const ACTOR_LABELS = { AI: "from an email", RULE: "from an email", USER: "by you" } as const;

const formatDate = (iso: string) => new Date(iso).toLocaleDateString(undefined, { day: "numeric", month: "short" });

const formatDateTime = (iso: string) =>
  new Date(iso).toLocaleString(undefined, { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });

export default function Board() {
  // Cards change when the worker sorts new mail, so refresh now and then.
  const board = useQuery({ queryKey: ["processes"], queryFn: getBoard, refetchInterval: 60_000 });

  if (board.isPending) return <p className="mt-6 text-sm text-slate-500">Loading…</p>;
  if (board.isError) return <p className="mt-6 text-sm text-red-600">Could not load the board.</p>;

  const cards = board.data;
  const columns = COLUMNS.filter((c) => c.always || cards.some((card) => card.stage === c.stage));

  return (
    <section className="mt-6">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <h2 className="text-lg font-medium">
          {cards.length} application{cards.length === 1 ? "" : "s"}
        </h2>
        <AddCard />
      </div>
      {cards.length === 0 && (
        <p className="mt-4 text-sm text-slate-500">
          No applications yet. Cards appear here when application emails are sorted, or add one by hand.
        </p>
      )}
      <Attention />
      <div className="mt-4 flex gap-4 overflow-x-auto pb-4">
        {columns.map((column) => {
          const inColumn = cards.filter((card) => card.stage === column.stage);
          return (
            <section key={column.stage} className="w-64 shrink-0" aria-label={column.label}>
              <h3 className="flex items-baseline justify-between px-1 text-sm font-medium text-slate-700">
                {column.label}
                <span className="text-xs text-slate-500">{inColumn.length}</span>
              </h3>
              <ul className="mt-2 flex min-h-24 flex-col gap-2 rounded-xl bg-slate-100 p-2">
                {inColumn.map((card) => (
                  <BoardCard key={card.id} card={card} />
                ))}
              </ul>
            </section>
          );
        })}
      </div>
    </section>
  );
}

function BoardCard({ card }: { card: Card }) {
  const qc = useQueryClient();
  const [open, setOpen] = useState(false);
  const move = useMutation({
    mutationFn: (stage: Stage) => updateCard(card.id, { stage }),
    onSuccess: () => {
      qc.invalidateQueries({ queryKey: ["processes"] });
    },
  });

  return (
    <li className="rounded-lg border border-slate-200 bg-white p-3 shadow-sm">
      <p className="font-medium break-words">{card.company}</p>
      {card.role && <p className="text-sm text-slate-600">{card.role}</p>}
      {card.nextDeadline && (
        <p className="mt-1 text-xs font-medium text-red-700">
          {KIND_LABELS[card.nextDeadline.kind]}: {formatDateTime(card.nextDeadline.dueAt)}
        </p>
      )}
      <p className="mt-1 text-xs text-slate-500">
        {card.appliedAt ? `Applied ${formatDate(card.appliedAt)}` : card.lastActivityAt && `Updated ${formatDate(card.lastActivityAt)}`}
        {card.emailCount > 0 && ` · ${card.emailCount} email${card.emailCount === 1 ? "" : "s"}`}
      </p>
      <div className="mt-2 flex items-center justify-between gap-2">
        <label className="sr-only" htmlFor={`stage-${card.id}`}>
          Move {card.company} to
        </label>
        <select
          id={`stage-${card.id}`}
          value={card.stage}
          disabled={move.isPending}
          onChange={(e) => move.mutate(e.target.value as Stage)}
          className="rounded border border-slate-300 bg-white px-1 py-0.5 text-xs"
        >
          {COLUMNS.map((c) => (
            <option key={c.stage} value={c.stage}>
              {c.label}
            </option>
          ))}
        </select>
        <button
          type="button"
          onClick={() => setOpen(!open)}
          aria-expanded={open}
          className="text-xs text-slate-600 underline hover:text-slate-900"
        >
          {open ? "Hide history" : "History"}
        </button>
      </div>
      {move.isError && <p className="mt-1 text-xs text-red-600">Could not move the card. Try again.</p>}
      {open && <History cardId={card.id} />}
    </li>
  );
}

function History({ cardId }: { cardId: string }) {
  const history = useQuery({ queryKey: ["processes", cardId, "events"], queryFn: () => getCardHistory(cardId) });

  if (history.isPending) return <p className="mt-2 text-xs text-slate-500">Loading…</p>;
  if (history.isError) return <p className="mt-2 text-xs text-red-600">Could not load the history.</p>;

  const { events, emails, deadlines } = history.data;
  return (
    <div className="mt-2 space-y-2 border-t border-slate-100 pt-2 text-xs">
      {deadlines.length > 0 && (
        <ul>
          {deadlines.map((d) => (
            <li key={d.id}>
              {KIND_LABELS[d.kind]}: {d.title}, {formatDateTime(d.dueAt)}
            </li>
          ))}
        </ul>
      )}
      <ol className="space-y-0.5 text-slate-600">
        {events.map((e, i) => (
          <li key={i}>
            {formatDate(e.at)}: {e.fromStage ? `${STAGE_LABELS[e.fromStage]} → ` : "Added as "}
            {STAGE_LABELS[e.toStage]} {ACTOR_LABELS[e.createdBy]}
          </li>
        ))}
      </ol>
      {emails.length > 0 && (
        <ul className="space-y-1">
          {emails.map((m) => (
            <li key={m.id} className="rounded bg-slate-50 p-1.5">
              <p className="font-medium">{m.subject || "(no subject)"}</p>
              <p className="text-slate-500">
                {m.fromName ?? m.fromEmail}, {formatDate(m.receivedAt)}
              </p>
              {m.summary && <p className="text-slate-600">{m.summary}</p>}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function AddCard() {
  const qc = useQueryClient();
  const [company, setCompany] = useState("");
  const [role, setRole] = useState("");
  const add = useMutation({
    mutationFn: () => addCard({ company, role: role || undefined }),
    onSuccess: () => {
      setCompany("");
      setRole("");
      qc.invalidateQueries({ queryKey: ["processes"] });
    },
  });

  const submit = (e: FormEvent) => {
    e.preventDefault();
    if (company.trim()) add.mutate();
  };

  return (
    <form onSubmit={submit} className="flex flex-wrap items-end gap-2 text-sm">
      <label className="flex flex-col text-xs text-slate-600">
        Company
        <input
          value={company}
          onChange={(e) => setCompany(e.target.value)}
          maxLength={200}
          required
          className="mt-0.5 w-40 rounded border border-slate-300 px-2 py-1 text-sm text-slate-900"
        />
      </label>
      <label className="flex flex-col text-xs text-slate-600">
        Role (optional)
        <input
          value={role}
          onChange={(e) => setRole(e.target.value)}
          maxLength={200}
          className="mt-0.5 w-40 rounded border border-slate-300 px-2 py-1 text-sm text-slate-900"
        />
      </label>
      <button
        type="submit"
        disabled={add.isPending}
        className="rounded bg-slate-900 px-3 py-1.5 font-medium text-white hover:bg-slate-700 disabled:opacity-50"
      >
        Add application
      </button>
      {add.isError && (
        <p className="w-full text-xs text-red-600" role="alert">
          {add.error instanceof ApiError ? add.error.message : "Could not add the application."}
        </p>
      )}
    </form>
  );
}
