"use client";

import { useParams, useRouter } from "next/navigation";
import { useState } from "react";
import {
  api,
  type DocumentDto,
  type InvoiceSummary,
  type PageDto,
  type PageResult,
  type ProcessingEvent,
} from "@/lib/api";
import { usePolling } from "@/lib/usePolling";
import { Badge, Button, Card, Empty, ErrorBox, FileIcon, Loading, PageHeader, ProgressBar, Segmented } from "@/components/ui";
import { Icon } from "@/components/Icon";
import { DocumentStatusBadge } from "@/components/StatusBadge";
import { STAGE_LABEL } from "@/components/DocumentsTable";
import { InvoicesTable } from "@/components/InvoicesTable";
import { DocumentViewer } from "@/components/DocumentViewer";
import { cn, dateTime, duration, fileSize } from "@/lib/format";

interface DocumentView {
  doc: DocumentDto;
  events: ProcessingEvent[];
  invoices: PageResult<InvoiceSummary>;
}

/** One document: live progress, processing timeline, extracted invoices and raw page text. */
export default function DocumentPage() {
  const { id } = useParams<{ id: string }>();
  const router = useRouter();
  const [tab, setTab] = useState<"invoices" | "timeline" | "text" | "file">("invoices");
  const [actionError, setActionError] = useState<string | null>(null);

  const view = usePolling<DocumentView>(
    async () => {
      const [doc, events, invoices] = await Promise.all([api.getDocument(id), api.getEvents(id), api.getDocumentInvoices(id)]);
      return { doc, events, invoices };
    },
    (v) => v?.doc.status === "QUEUED" || v?.doc.status === "PROCESSING",
    { activeMs: 1500, deps: [id] },
  );

  async function reprocess() {
    setActionError(null);
    try {
      await api.reprocess(id);
      view.restart();
    } catch (e) {
      setActionError(e instanceof Error ? e.message : String(e));
    }
  }

  async function remove() {
    if (!window.confirm("Delete this document and all extracted data?")) return;
    await api.deleteDocument(id);
    router.push("/documents");
  }

  if (view.error && !view.data) return <ErrorBox message={view.error} />;
  if (!view.data) return <Loading />;

  const { doc, events, invoices } = view.data;
  const busy = doc.status === "QUEUED" || doc.status === "PROCESSING";

  return (
    <>
      <PageHeader
        back={{ href: "/documents", label: "Documents" }}
        title={
          <span className="flex items-center gap-3">
            <FileIcon type={doc.fileType} className="h-11 w-11" />
            <span className="min-w-0 break-all">{doc.fileName}</span>
          </span>
        }
        subtitle={`${doc.fileType} · ${fileSize(doc.sizeBytes)} · uploaded ${dateTime(doc.createdAt)}`}
        actions={
          <>
            <Button variant="secondary" icon="refresh" onClick={reprocess} disabled={busy}>Reprocess</Button>
            <Button variant="danger" icon="trash" onClick={remove} disabled={busy}>Delete</Button>
          </>
        }
      />
      {actionError && <div className="mb-4"><ErrorBox message={actionError} /></div>}

      {/* ---- status summary ---- */}
      <Card className="mb-6">
        <div className="grid gap-6 md:grid-cols-[auto_1fr_auto] md:items-center">
          <div>
            <div className="mb-1.5 text-xs font-medium text-slate-500">Status</div>
            <DocumentStatusBadge status={doc.status} />
          </div>
          <div>
            <div className="mb-1.5 flex justify-between text-xs font-medium text-slate-500">
              <span>{STAGE_LABEL[doc.stage ?? ""] ?? doc.stage}</span><span className="tabular-nums">{doc.progress}%</span>
            </div>
            <ProgressBar value={doc.progress} active={busy}
                         tone={doc.status === "FAILED" ? "red" : doc.status === "COMPLETED" ? "green" : "indigo"} />
          </div>
          <div className="grid grid-cols-3 gap-2">
            <Metric label="Pages" value={doc.pageCount ?? "—"} />
            <Metric label="Invoices" value={doc.invoiceCount} />
            <Metric label="To review" value={doc.reviewCount} warn={doc.reviewCount > 0} />
          </div>
        </div>
        {doc.errorMessage && <div className="mt-5"><ErrorBox message={doc.errorMessage} /></div>}
      </Card>

      {/* ---- tabs ---- */}
      <Segmented
        className="mb-5"
        value={tab}
        onChange={setTab}
        options={[
          { value: "invoices", label: "Invoices", count: invoices.total },
          { value: "timeline", label: "Processing history", count: events.length },
          { value: "text", label: "Extracted text" },
          { value: "file", label: "Original file" },
        ]}
      />

      {tab === "invoices" && <Card padded={false}><InvoicesTable invoices={invoices.items} showFile={false} /></Card>}
      {tab === "timeline" && <Card><Timeline events={events} /></Card>}
      {tab === "text" && <PagesText documentId={id} />}
      {tab === "file" && <DocumentViewer documentId={doc.id} fileName={doc.fileName} fileType={doc.fileType} height="h-[75vh]" />}
    </>
  );
}

function Metric({ label, value, warn = false }: { label: string; value: React.ReactNode; warn?: boolean }) {
  return (
    <div className={cn("min-w-20 rounded-lg px-3 py-2 text-center ring-1", warn ? "bg-amber-50 ring-amber-200" : "bg-sand-50 ring-stone-200")}>
      <div className={cn("text-lg font-bold tabular-nums", warn ? "text-amber-700" : "text-slate-900")}>{value}</div>
      <div className="text-[11px] font-medium text-slate-500">{label}</div>
    </div>
  );
}

function Timeline({ events }: { events: ProcessingEvent[] }) {
  if (events.length === 0) return <Empty icon="clock">No events yet.</Empty>;
  const style = {
    INFO: { ring: "bg-brand-50 text-brand-600 ring-brand-200", icon: "check" as const },
    WARN: { ring: "bg-amber-50 text-amber-600 ring-amber-200", icon: "warning" as const },
    ERROR: { ring: "bg-red-50 text-red-600 ring-red-200", icon: "error" as const },
  };
  return (
    <ol className="relative space-y-5 before:absolute before:top-2 before:bottom-2 before:left-4 before:w-px before:bg-stone-200">
      {events.map((e, i) => (
        <li key={i} className="relative flex gap-4">
          <span className={cn("relative z-10 grid h-8 w-8 shrink-0 place-items-center rounded-full ring-1", style[e.level].ring)}>
            <Icon name={style[e.level].icon} className="h-4 w-4" strokeWidth={2} />
          </span>
          <div className="min-w-0 flex-1 pt-1">
            <div className="flex flex-wrap items-center gap-2 text-xs text-slate-500">
              <Badge>{e.stage}</Badge>
              <span>{dateTime(e.createdAt)}</span>
              {e.durationMs !== null && <span className="rounded bg-stone-100 px-1.5 py-0.5 font-mono text-[11px]">{duration(e.durationMs)}</span>}
            </div>
            <p className={cn("mt-1 text-sm", e.level === "ERROR" ? "text-red-700" : "text-slate-700")}>{e.message}</p>
          </div>
        </li>
      ))}
    </ol>
  );
}

function PagesText({ documentId }: { documentId: string }) {
  const pages = usePolling<PageDto[]>(() => api.getPages(documentId), () => false, { deps: [documentId] });
  if (pages.error) return <ErrorBox message={pages.error} />;
  if (!pages.data) return <Loading />;
  if (pages.data.length === 0) return <Card><Empty icon="text">No text extracted yet.</Empty></Card>;
  return (
    <div className="space-y-4">
      {pages.data.map((p) => (
        <Card
          key={p.pageNumber}
          title={`Page ${p.pageNumber}`}
          icon="text"
          actions={
            <>
              <Badge tone={p.source === "OCR" ? "amber" : "gray"}>{p.source.replace("_", " ")}</Badge>
              {p.ocrConfidence !== null && <Badge tone="blue">OCR {Math.round(p.ocrConfidence)}%</Badge>}
            </>
          }
        >
          <pre className="max-h-96 overflow-auto rounded-lg bg-sand-50 p-4 font-mono text-xs leading-relaxed whitespace-pre-wrap text-slate-700 ring-1 ring-stone-200">{p.text || "(no text)"}</pre>
        </Card>
      ))}
    </div>
  );
}
