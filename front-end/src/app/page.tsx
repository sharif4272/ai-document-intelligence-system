"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import { api, type DocumentDto, type PageResult, type Stats } from "@/lib/api";
import { usePolling } from "@/lib/usePolling";
import { Button, Card, ErrorBox, Loading, Notice, StatCard } from "@/components/ui";
import { Icon } from "@/components/Icon";
import { UploadZone } from "@/components/UploadZone";
import { DocumentsTable, isActive } from "@/components/DocumentsTable";

/** "Good morning" / "Good afternoon" / "Good evening" by the local clock. */
function greeting(date: Date): string {
  const h = date.getHours();
  return h < 12 ? "Good morning" : h < 18 ? "Good afternoon" : "Good evening";
}

/** Overview: greeting banner, key numbers, upload area and the most recent documents with live progress. */
export default function DashboardPage() {
  const docs = usePolling<PageResult<DocumentDto>>(
    () => api.listDocuments(0, 8),
    (d) => isActive(d?.items),
    { activeMs: 2000, idleMs: 15000 },
  );
  const stats = usePolling<Stats>(() => api.stats(), () => isActive(docs.data?.items), { activeMs: 3000, idleMs: 15000 });
  const [retryMsg, setRetryMsg] = useState<string | null>(null);

  // The clock is read in the browser only (after the first render), so server and browser HTML always match.
  const [now, setNow] = useState<Date | null>(null);
  useEffect(() => {
    const tick = () => setNow(new Date());
    const first = setTimeout(tick, 0);           // right after the first render
    const every = setInterval(tick, 60_000);     // keep the greeting correct if the page stays open
    return () => { clearTimeout(first); clearInterval(every); };
  }, []);

  const s = stats.data;
  const sum = (r?: Record<string, number>) => (r ? Object.values(r).reduce((a, b) => a + b, 0) : 0);
  const invoicesTotal = sum(s?.invoicesByStatus);
  const failed = s?.documentsByStatus.FAILED ?? 0;
  const inProgress = s ? s.queuedJobs + s.runningJobs : 0;
  const needsReview = s?.invoicesByStatus.NEEDS_REVIEW ?? 0;

  async function retryFailed() {
    const r = await api.retryFailed();
    setRetryMsg(`${r.requeued} document(s) queued again.`);
    docs.restart();
    stats.restart();
  }

  return (
    <>
      {/* ---------------- greeting banner ---------------- */}
      <section className="dot-grid relative mb-8 overflow-hidden rounded-2xl bg-ink-900 px-8 py-8 text-white shadow-lift">
        <span className="absolute inset-y-0 left-0 w-1 bg-accent-400" />
        <div className="relative flex flex-wrap items-center justify-between gap-6">
          <div className="max-w-xl">
            <div className="mb-2 text-sm text-brand-200">
              {now ? now.toLocaleDateString("en-GB", { weekday: "long", day: "numeric", month: "long", year: "numeric" }) : " "}
            </div>
            <h1 className="text-2xl font-bold tracking-tight sm:text-3xl">{now ? greeting(now) : "Welcome"}</h1>
            <p className="mt-2 text-sm leading-relaxed text-slate-300">
              {s
                ? needsReview > 0
                  ? `${needsReview} invoice(s) are waiting for your review.`
                  : "Nothing is waiting for review. Upload new invoices below."
                : "Upload invoices as PDF, image or spreadsheet and follow their processing here."}
            </p>
          </div>
          <div className="flex flex-wrap gap-3">
            <Link href="/invoices?status=NEEDS_REVIEW" className="inline-flex items-center gap-2 rounded-lg bg-accent-400 px-4 py-2.5 text-sm font-semibold text-ink-900 transition-colors hover:bg-accent-300">
              <Icon name="pencil" className="h-4 w-4" /> Open review queue
            </Link>
            <Link href="/search" className="inline-flex items-center gap-2 rounded-lg bg-white/10 px-4 py-2.5 text-sm font-semibold text-white ring-1 ring-white/20 transition-colors hover:bg-white/15">
              <Icon name="search" className="h-4 w-4" /> Search
            </Link>
          </div>
        </div>
      </section>

      {(docs.error || stats.error) && <div className="mb-6"><ErrorBox message={docs.error ?? stats.error ?? ""} /></div>}

      {/* ---------------- key numbers ---------------- */}
      <div className="mb-8 grid grid-cols-1 gap-4 sm:grid-cols-2 xl:grid-cols-4">
        <StatCard label="Documents" icon="documents" tone="teal" href="/documents"
                  value={s ? sum(s.documentsByStatus) : "–"}
                  hint={s ? `${s.documentsByStatus.COMPLETED ?? 0} processed` : " "} />
        <StatCard label="Invoices" icon="invoice" tone="blue" href="/invoices?status="
                  value={s ? invoicesTotal : "–"}
                  hint={s ? `${s.invoicesByStatus.VALIDATED ?? 0} passed checks · ${s.invoicesByStatus.APPROVED ?? 0} approved` : " "} />
        <StatCard label="Needs review" icon="warning" tone="amber" href="/invoices?status=NEEDS_REVIEW"
                  value={s ? needsReview : "–"}
                  hint="Failed one or more checks" />
        <StatCard label="Queued / failed" icon={failed > 0 ? "error" : "clock"} tone={failed > 0 ? "red" : "stone"}
                  value={s ? <>{inProgress}<span className="text-stone-300"> / </span>{failed}</> : "–"}
                  hint={inProgress > 0 ? "Processing in the background" : failed > 0 ? "Some files could not be read" : "Nothing running"} />
      </div>

      {/* ---------------- upload + invoice breakdown + recent documents ---------------- */}
      <div className="grid gap-6 lg:grid-cols-3">
        <div className="space-y-6 lg:col-span-1">
          <Card title="Upload documents" subtitle="Drag and drop, or choose files" icon="cloudUpload">
            <UploadZone onUploaded={() => { docs.restart(); stats.restart(); }} />
          </Card>
          <Card title="Invoice status" subtitle={`${invoicesTotal} invoice(s) in total`} icon="check">
            <StatusBreakdown stats={s} total={invoicesTotal} />
          </Card>
        </div>

        <Card
          title="Recent documents"
          subtitle="Updates automatically while files are processing"
          icon="clock"
          className="lg:col-span-2"
          padded={false}
          actions={
            <>
              {failed > 0 && <Button variant="secondary" size="sm" icon="refresh" onClick={retryFailed}>Retry failed</Button>}
              <Link href="/documents" className="inline-flex items-center gap-1 text-sm font-medium text-brand-600 hover:text-brand-700">
                View all <Icon name="arrowRight" className="h-4 w-4" />
              </Link>
            </>
          }
        >
          {retryMsg && <div className="px-3 pt-2"><Notice ok>{retryMsg}</Notice></div>}
          {docs.loading ? <Loading /> : <DocumentsTable documents={docs.data?.items ?? []} compact />}
        </Card>
      </div>
    </>
  );
}

/** Stacked bar + legend: how many invoices passed the checks, need review or are approved. */
function StatusBreakdown({ stats, total }: { stats: Stats | undefined; total: number }) {
  const rows = [
    { key: "VALIDATED", label: "Passed checks", color: "bg-emerald-500" },
    { key: "NEEDS_REVIEW", label: "Needs review", color: "bg-amber-400" },
    { key: "APPROVED", label: "Approved", color: "bg-brand-500" },
  ];
  const count = (k: string) => stats?.invoicesByStatus[k] ?? 0;
  return (
    <div>
      <div className="mb-5 flex h-2.5 w-full gap-0.5 overflow-hidden rounded-full bg-stone-100">
        {total > 0 && rows.map((r) => (
          <div key={r.key} className={`${r.color} transition-all duration-700`} style={{ width: `${(count(r.key) / total) * 100}%` }} />
        ))}
      </div>
      <ul className="space-y-1">
        {rows.map((r) => (
          <li key={r.key}>
            <Link href={`/invoices?status=${r.key}`} className="flex items-center justify-between rounded-md px-2 py-1.5 text-sm transition-colors hover:bg-sand-50">
              <span className="flex items-center gap-2.5 text-slate-600">
                <span className={`h-2.5 w-2.5 rounded-sm ${r.color}`} /> {r.label}
              </span>
              <span className="font-semibold tabular-nums text-slate-900">
                {count(r.key)}
                <span className="ml-2 text-xs font-normal text-slate-400">{total ? Math.round((count(r.key) / total) * 100) : 0}%</span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  );
}
