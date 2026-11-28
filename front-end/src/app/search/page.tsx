"use client";

import Link from "next/link";
import { Fragment, useState, type FormEvent } from "react";
import { api, type InvoiceSummary, type PageHit, type SearchMode } from "@/lib/api";
import { Button, Card, Empty, ErrorBox } from "@/components/ui";
import { Icon, type IconName } from "@/components/Icon";
import { InvoicesTable } from "@/components/InvoicesTable";
import { cn } from "@/lib/format";

type Mode = SearchMode | "pages";

const MODES: { value: Mode; label: string; hint: string; icon: IconName }[] = [
  { value: "hybrid", label: "Combined", hint: "Exact words and similar meaning together. Best for most searches.", icon: "check" },
  { value: "keyword", label: "Exact words", hint: "Only exact words, numbers and names.", icon: "text" },
  { value: "semantic", label: "By meaning", hint: "Finds invoices with a similar meaning, e.g. “cloud hosting costs”.", icon: "bolt" },
  { value: "pages", label: "Page text", hint: "Searches the raw text of every page.", icon: "documents" },
];

const EXAMPLES = ["office supplies", "consulting", "hosting", "medical"];

/** Search processed documents by keyword, by meaning (embeddings) or inside the raw page text. */
export default function SearchPage() {
  const [q, setQ] = useState("");
  const [mode, setMode] = useState<Mode>("hybrid");
  const [invoices, setInvoices] = useState<InvoiceSummary[] | null>(null);
  const [pages, setPages] = useState<PageHit[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function run(e?: FormEvent, query = q) {
    e?.preventDefault();
    if (!query.trim()) return;
    setBusy(true);
    setError(null);
    try {
      if (mode === "pages") {
        setPages(await api.searchPages(query));
        setInvoices(null);
      } else {
        setInvoices(await api.search(query, mode));
        setPages(null);
      }
    } catch (err) {
      setError(err instanceof Error ? err.message : String(err));
    } finally {
      setBusy(false);
    }
  }

  return (
    <>
      {/* ---------------- search box ---------------- */}
      <section className="mb-8 text-center">
        <h1 className="text-2xl font-bold tracking-tight text-slate-900">Search documents</h1>
        <p className="mt-1.5 text-sm text-slate-500">Look up invoices by number, supplier or amount, or describe what you need.</p>

        <form onSubmit={run} className="mx-auto mt-6 flex max-w-3xl items-center gap-2 rounded-xl border border-stone-300 bg-white p-1.5 shadow-card focus-within:border-brand-400 focus-within:ring-4 focus-within:ring-brand-100">
          <Icon name="search" className="ml-3 h-5 w-5 shrink-0 text-slate-400" />
          <input
            className="min-w-0 flex-1 bg-transparent px-2 py-2 text-base text-slate-800 placeholder:text-slate-400 focus:outline-none"
            placeholder="e.g. BSC-2024-1026, Bright Supplies, “printer supplies in April”"
            value={q}
            onChange={(e) => setQ(e.target.value)}
            autoFocus
          />
          <Button type="submit" disabled={busy} className="px-5">{busy ? "Searching…" : "Search"}</Button>
        </form>

        <div className="mx-auto mt-4 flex max-w-3xl flex-wrap justify-center gap-2">
          {MODES.map((m) => (
            <button
              key={m.value}
              type="button"
              onClick={() => setMode(m.value)}
              className={cn("inline-flex items-center gap-1.5 rounded-full px-3.5 py-1.5 text-xs font-semibold ring-1 transition-colors",
                mode === m.value
                  ? "bg-ink-900 text-white ring-ink-900"
                  : "bg-white text-slate-600 ring-stone-300 hover:bg-sand-50")}
            >
              <Icon name={m.icon} className="h-3.5 w-3.5" strokeWidth={2} />
              {m.label}
            </button>
          ))}
        </div>
        <p className="mt-2 text-xs text-slate-500">{MODES.find((m) => m.value === mode)?.hint}</p>
      </section>

      {error && <div className="mb-4"><ErrorBox message={error} /></div>}

      {!invoices && !pages && (
        <div className="flex flex-wrap items-center justify-center gap-2 text-sm text-slate-500">
          Try:
          {EXAMPLES.map((ex) => (
            <button key={ex} type="button" onClick={() => { setQ(ex); run(undefined, ex); }}
                    className="rounded-md bg-white px-3 py-1 text-slate-700 ring-1 ring-stone-200 transition-colors hover:text-brand-700 hover:ring-brand-200">
              {ex}
            </button>
          ))}
        </div>
      )}

      {invoices && (
        <Card title={`${invoices.length} invoice(s)`} subtitle="Best match first" icon="invoice" padded={false}>
          <InvoicesTable invoices={invoices} showScore />
        </Card>
      )}

      {pages && (
        <Card title={`${pages.length} page(s)`} subtitle="Matches inside the page text" icon="documents">
          {pages.length === 0 ? <Empty icon="search">No matching pages.</Empty> : (
            <ul className="space-y-3">
              {pages.map((hit, i) => (
                <li key={i} className="rounded-lg border border-stone-200 bg-sand-50 p-4 transition-colors hover:border-brand-200">
                  <Link href={`/documents/${hit.documentId}`} className="flex items-center gap-2 text-sm font-semibold text-slate-800 hover:text-brand-700">
                    {hit.fileName}
                    <span className="rounded bg-white px-1.5 py-0.5 text-[11px] font-medium text-slate-500 ring-1 ring-stone-200">page {hit.pageNumber}</span>
                  </Link>
                  <p className="mt-2 text-sm leading-relaxed text-slate-600"><Highlighted text={hit.snippet} /></p>
                </li>
              ))}
            </ul>
          )}
        </Card>
      )}
    </>
  );
}

/** The backend marks matches as <<word>>; render them as <mark> without using innerHTML. */
function Highlighted({ text }: { text: string }) {
  const parts = text.split(/<<|>>/);
  return (
    <>
      {parts.map((part, i) => (i % 2 === 1 ? <mark key={i}>{part}</mark> : <Fragment key={i}>{part}</Fragment>))}
    </>
  );
}
