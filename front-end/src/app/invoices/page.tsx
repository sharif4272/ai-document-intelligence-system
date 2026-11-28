"use client";

import { Suspense, useState, type FormEvent } from "react";
import { useSearchParams } from "next/navigation";
import { api, type InvoiceFilter, type InvoiceSummary, type PageResult, type Stats } from "@/lib/api";
import { usePolling } from "@/lib/usePolling";
import { Button, Card, ErrorBox, Loading, PageHeader, Pagination, Segmented } from "@/components/ui";
import { Icon } from "@/components/Icon";
import { InvoicesTable } from "@/components/InvoicesTable";

const TABS = [
  { value: "NEEDS_REVIEW", label: "Needs review" },
  { value: "VALIDATED", label: "Validated" },
  { value: "APPROVED", label: "Approved" },
  { value: "", label: "All" },
];
const PAGE_SIZE = 25;

export default function InvoicesPage() {
  // useSearchParams must be inside a Suspense boundary (it reads the URL on the client).
  return (
    <Suspense fallback={<Loading />}>
      <InvoiceList />
    </Suspense>
  );
}

/** Review queue + keyword search + structured filters. */
function InvoiceList() {
  const params = useSearchParams();
  const [status, setStatus] = useState(params.get("status") ?? "NEEDS_REVIEW");
  const [page, setPage] = useState(0);
  const [form, setForm] = useState<InvoiceFilter>({});
  const [filter, setFilter] = useState<InvoiceFilter>({});
  const [showFilters, setShowFilters] = useState(false);

  const result = usePolling<PageResult<InvoiceSummary>>(
    () => api.listInvoices({ ...filter, status: status || undefined, page, size: PAGE_SIZE }),
    () => false,
    { idleMs: 20000, deps: [status, page, JSON.stringify(filter)] },
  );

  function apply(e: FormEvent) {
    e.preventDefault();
    setPage(0);
    setFilter({ ...form });
  }

  function reset() {
    setForm({});
    setFilter({});
    setPage(0);
  }

  // Counts for the tabs come from the cheap /api/stats endpoint.
  const stats = usePolling<Stats>(() => api.stats(), () => false, { idleMs: 20000 });
  const counts = stats.data?.invoicesByStatus;
  const tabs = TABS.map((t) => ({
    ...t,
    count: counts ? (t.value ? counts[t.value] ?? 0 : Object.values(counts).reduce((a, b) => a + b, 0)) : undefined,
  }));

  const total = result.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));
  const activeFilters = Object.values(filter).filter((v) => v !== undefined && v !== "").length;
  const set = (key: keyof InvoiceFilter) => (e: { target: { value: string } }) => setForm((f) => ({ ...f, [key]: e.target.value }));

  return (
    <>
      <PageHeader title="Invoices" subtitle="Check flagged invoices and correct the extracted values." />

      {/* keyword bar + filter toggle */}
      <form onSubmit={apply} className="mb-5 space-y-4">
        <div className="flex flex-wrap items-center gap-3">
          <Segmented options={tabs} value={status} onChange={(v) => { setStatus(v); setPage(0); }} />
          <div className="relative min-w-64 flex-1">
            <Icon name="search" className="pointer-events-none absolute top-1/2 left-3.5 h-4 w-4 -translate-y-1/2 text-slate-400" />
            <input className="input pl-10" placeholder="Search by number, supplier or text" value={form.q ?? ""} onChange={set("q")} />
          </div>
          <Button type="button" variant="secondary" icon="filter" onClick={() => setShowFilters((v) => !v)}>
            Filters{activeFilters > 0 && <span className="rounded-full bg-brand-600 px-1.5 text-[11px] text-white">{activeFilters}</span>}
          </Button>
          <Button type="submit">Apply</Button>
        </div>

        {showFilters && (
          <Card>
            <div className="grid grid-cols-2 gap-4 md:grid-cols-3 lg:grid-cols-6">
              <Field label="Supplier"><input className="input" placeholder="Any" value={form.supplier ?? ""} onChange={set("supplier")} /></Field>
              <Field label="Currency"><input className="input" placeholder="e.g. USD" value={form.currency ?? ""} onChange={set("currency")} /></Field>
              <Field label="Date from"><input className="input" type="date" value={form.dateFrom ?? ""} onChange={set("dateFrom")} /></Field>
              <Field label="Date to"><input className="input" type="date" value={form.dateTo ?? ""} onChange={set("dateTo")} /></Field>
              <Field label="Min total"><input className="input" type="number" step="0.01" placeholder="0.00" value={form.minTotal ?? ""} onChange={set("minTotal")} /></Field>
              <Field label="Max total"><input className="input" type="number" step="0.01" placeholder="0.00" value={form.maxTotal ?? ""} onChange={set("maxTotal")} /></Field>
            </div>
            <div className="mt-4 flex justify-end gap-2">
              <Button type="button" variant="ghost" onClick={reset}>Reset all</Button>
              <Button type="submit">Apply filters</Button>
            </div>
          </Card>
        )}
      </form>

      {result.error && <div className="mb-4"><ErrorBox message={result.error} /></div>}

      <Card title={`${total} invoice(s)`} icon="invoice" padded={false}>
        {result.loading ? <Loading /> : <InvoicesTable invoices={result.data?.items ?? []} />}
        <Pagination page={page} pages={pages} onChange={setPage} />
      </Card>
    </>
  );
}

function Field({ label, children }: { label: string; children: React.ReactNode }) {
  return (
    <label className="block">
      <span className="mb-1.5 block text-xs font-medium text-slate-600">{label}</span>
      {children}
    </label>
  );
}
