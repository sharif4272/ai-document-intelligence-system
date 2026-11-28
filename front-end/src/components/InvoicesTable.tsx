"use client";

import Link from "next/link";
import type { InvoiceSummary } from "@/lib/api";
import { Confidence, InvoiceStatusBadge } from "@/components/StatusBadge";
import { Empty } from "@/components/ui";
import { date, money } from "@/lib/format";

/** Invoice list used by the review queue, document details and search results. */
export function InvoicesTable({ invoices, showFile = true, showScore = false }: {
  invoices: InvoiceSummary[];
  showFile?: boolean;
  showScore?: boolean;
}) {
  if (invoices.length === 0) return <Empty icon="invoice">No invoices found.</Empty>;
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="table-head">
          <tr>
            <th>Invoice</th>
            <th>Supplier</th>
            <th>Date</th>
            <th className="text-right!">Total</th>
            <th>Status</th>
            <th className="text-right!">Issues</th>
            <th>Confidence</th>
            {showFile && <th>Source</th>}
            {showScore && <th className="text-right!">Score</th>}
          </tr>
        </thead>
        <tbody className="table-body divide-y divide-stone-100">
          {invoices.map((inv) => (
            <tr key={inv.id} className="group transition-colors hover:bg-sand-50">
              <td>
                <Link href={`/invoices/${inv.id}`} className="block">
                  <span className="font-semibold whitespace-nowrap text-slate-800 group-hover:text-brand-700">
                    {inv.invoiceNumber ?? <span className="font-normal italic text-slate-400">no number</span>}
                  </span>
                  <span className="mt-0.5 block text-xs text-slate-500">
                    {inv.extractionSource === "LLM" ? "From document" : "From spreadsheet"}
                  </span>
                </Link>
              </td>
              <td className="max-w-56">
                <span className="flex items-center gap-2.5">
                  <Avatar name={inv.supplierName} />
                  <span className="truncate text-slate-700">{inv.supplierName ?? "—"}</span>
                </span>
              </td>
              <td className="whitespace-nowrap text-slate-600">{date(inv.invoiceDate)}</td>
              <td className="text-right font-semibold whitespace-nowrap tabular-nums text-slate-900">{money(inv.total, inv.currency)}</td>
              <td><InvoiceStatusBadge status={inv.status} /></td>
              <td className="text-right tabular-nums">
                {inv.issueCount > 0
                  ? <span className="rounded-full bg-amber-50 px-2 py-0.5 font-semibold text-amber-700 ring-1 ring-amber-200">{inv.issueCount}</span>
                  : <span className="text-slate-400">0</span>}
              </td>
              <td><Confidence value={inv.overallConfidence} /></td>
              {showFile && (
                <td className="max-w-48 text-xs">
                  <Link href={`/documents/${inv.documentId}`} className="block truncate text-slate-500 hover:text-brand-600">
                    {inv.fileName}{inv.pageFrom ? ` · p.${inv.pageFrom}${inv.pageTo && inv.pageTo !== inv.pageFrom ? `–${inv.pageTo}` : ""}` : ""}
                  </Link>
                </td>
              )}
              {showScore && <td className="text-right font-mono text-xs tabular-nums text-slate-500">{inv.score?.toFixed(3) ?? "—"}</td>}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** Supplier initials in a coloured circle; the colour is derived from the name, so it stays the same everywhere. */
const AVATAR_COLORS = [
  "bg-brand-100 text-brand-700",
  "bg-sky-100 text-sky-700",
  "bg-amber-100 text-amber-800",
  "bg-rose-100 text-rose-700",
  "bg-lime-100 text-lime-800",
  "bg-indigo-100 text-indigo-700",
];

function Avatar({ name }: { name: string | null }) {
  const clean = (name ?? "?").replace(/[^A-Za-z0-9 ]/g, "").trim();
  const initials = clean.split(/\s+/).slice(0, 2).map((w) => w[0]).join("").toUpperCase() || "?";
  const hash = [...clean].reduce((h, c) => (h * 31 + c.charCodeAt(0)) >>> 0, 7);
  return (
    <span className={`grid h-8 w-8 shrink-0 place-items-center rounded-full text-[11px] font-bold ${AVATAR_COLORS[hash % AVATAR_COLORS.length]}`}>
      {initials}
    </span>
  );
}
