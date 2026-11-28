import type { LineItem } from "@/lib/api";
import { cn, date, money } from "@/lib/format";

/**
 * A clean, modern rendering of an invoice built from the extracted values.
 * It is shown next to the original scan ("Clean copy" tab) and updates live while the reviewer edits,
 * so it is easy to read what the system understood. Values with findings are underlined in amber.
 */
export function InvoicePaper({ values, items, flagged = [] }: {
  values: {
    invoiceNumber: string;
    invoiceDate: string;
    supplierName: string;
    customerName: string;
    currency: string;
    subtotal: number | null;
    tax: number | null;
    total: number | null;
  };
  items: LineItem[];
  /** field keys that have findings, e.g. ["total"] */
  flagged?: string[];
}) {
  const v = values;
  const mark = (key: string) => flagged.includes(key) && "underline decoration-amber-400 decoration-2 underline-offset-4";
  const empty = <span className="text-stone-300">—</span>;
  const lineSum = items.reduce((s, li) => s + (Number(li.amount) || 0), 0);

  return (
    <article className="mx-auto w-full max-w-[640px] overflow-hidden rounded-sm bg-white text-slate-800 shadow-lift ring-1 ring-black/5">
      {/* coloured top edge */}
      <div className="flex h-1.5">
        <span className="flex-1 bg-brand-600" />
        <span className="w-16 bg-accent-400" />
      </div>

      <div className="px-8 pt-8 pb-9">
        {/* ---------- header ---------- */}
        <header className="flex items-start justify-between gap-6">
          <div className="min-w-0">
            <div className="mb-3 grid h-10 w-10 place-items-center rounded-md bg-brand-50 text-sm font-bold text-brand-700">
              {initials(v.supplierName)}
            </div>
            <h2 className={cn("text-xl leading-tight font-semibold tracking-tight text-slate-900", mark("supplier_name"))}>
              {v.supplierName || "Unknown supplier"}
            </h2>
          </div>
          <div className="text-right">
            <div className="text-[11px] font-semibold tracking-[0.25em] text-brand-600 uppercase">Invoice</div>
            <div className={cn("mt-1 font-mono text-base font-semibold text-slate-900", mark("invoice_number"))}>
              {v.invoiceNumber || empty}
            </div>
          </div>
        </header>

        {/* ---------- meta ---------- */}
        <dl className="mt-8 grid grid-cols-3 gap-4 border-y border-stone-200 py-4 text-sm">
          <Meta label="Billed to" className={mark("customer_name")}>{v.customerName || empty}</Meta>
          <Meta label="Issue date" className={mark("invoice_date")}>{v.invoiceDate ? date(v.invoiceDate) : empty}</Meta>
          <Meta label="Currency" className={mark("currency")}>{v.currency || empty}</Meta>
        </dl>

        {/* ---------- line items ---------- */}
        <table className="mt-6 w-full text-sm">
          <thead>
            <tr className="text-[11px] font-semibold tracking-wider text-slate-400 uppercase">
              <th className="pb-2 text-left font-semibold">Description</th>
              <th className="w-14 pb-2 text-right font-semibold">Qty</th>
              <th className="w-24 pb-2 text-right font-semibold">Price</th>
              <th className="w-28 pb-2 text-right font-semibold">Amount</th>
            </tr>
          </thead>
          <tbody>
            {items.length === 0 ? (
              <tr><td colSpan={4} className="border-t border-stone-100 py-6 text-center text-xs text-slate-400">No line items</td></tr>
            ) : items.map((li, i) => (
              <tr key={i} className="border-t border-stone-100">
                <td className="py-2.5 pr-3 text-slate-700">{li.description || empty}</td>
                <td className="py-2.5 text-right text-slate-500 tabular-nums">{li.quantity ?? ""}</td>
                <td className="py-2.5 text-right text-slate-500 tabular-nums">{li.unitPrice != null ? money(li.unitPrice) : ""}</td>
                <td className="py-2.5 text-right font-medium text-slate-900 tabular-nums">{li.amount != null ? money(li.amount) : ""}</td>
              </tr>
            ))}
          </tbody>
        </table>

        {/* ---------- totals ---------- */}
        <div className="mt-4 flex justify-end">
          <dl className="w-64 text-sm">
            <Row label="Subtotal" className={mark("subtotal")}>{money(v.subtotal ?? (items.length ? lineSum : null))}</Row>
            <Row label="Tax" className={mark("tax")}>{money(v.tax)}</Row>
            <div className={cn("mt-2 flex items-baseline justify-between rounded-md bg-brand-600 px-3 py-2.5 text-white")}>
              <dt className="text-xs font-semibold tracking-wider uppercase opacity-80">Total</dt>
              <dd className={cn("text-lg font-bold tabular-nums", flagged.includes("total") && "underline decoration-accent-300 decoration-2 underline-offset-4")}>
                {money(v.total)} <span className="text-xs font-semibold opacity-80">{v.currency}</span>
              </dd>
            </div>
          </dl>
        </div>

        {/* ---------- footer ---------- */}
        <footer className="mt-10 flex items-center justify-between border-t border-dashed border-stone-200 pt-4 text-[11px] text-slate-400">
          <span>Clean copy made from the extracted values</span>
          {flagged.length > 0 && (
            <span className="flex items-center gap-1.5">
              <span className="h-0.5 w-4 rounded bg-amber-400" /> needs a check
            </span>
          )}
        </footer>
      </div>
    </article>
  );
}

function Meta({ label, children, className }: { label: string; children: React.ReactNode; className?: string | false }) {
  return (
    <div className="min-w-0">
      <dt className="text-[11px] font-semibold tracking-wider text-slate-400 uppercase">{label}</dt>
      <dd className={cn("mt-1 font-medium break-words text-slate-800", className)}>{children}</dd>
    </div>
  );
}

function Row({ label, children, className }: { label: string; children: React.ReactNode; className?: string | false }) {
  return (
    <div className="flex justify-between py-1 text-slate-600">
      <dt>{label}</dt>
      <dd className={cn("tabular-nums text-slate-800", className)}>{children}</dd>
    </div>
  );
}

function initials(name: string): string {
  const words = name.replace(/[^A-Za-z0-9 ]/g, "").trim().split(/\s+/).filter(Boolean);
  return words.slice(0, 2).map((w) => w[0]).join("").toUpperCase() || "?";
}
