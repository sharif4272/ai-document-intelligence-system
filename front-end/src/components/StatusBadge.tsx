import { Badge, type Tone } from "@/components/ui";
import type { DocumentStatus, InvoiceStatus, Severity } from "@/lib/api";
import { cn } from "@/lib/format";

const DOCUMENT: Record<DocumentStatus, { tone: Tone; label: string }> = {
  QUEUED: { tone: "gray", label: "Queued" },
  PROCESSING: { tone: "blue", label: "Processing" },
  COMPLETED: { tone: "green", label: "Completed" },
  FAILED: { tone: "red", label: "Failed" },
};

const INVOICE: Record<InvoiceStatus, { tone: Tone; label: string }> = {
  VALIDATED: { tone: "green", label: "Validated" },
  NEEDS_REVIEW: { tone: "amber", label: "Needs review" },
  APPROVED: { tone: "indigo", label: "Approved" },
};

const SEVERITY: Record<Severity, Tone> = { ERROR: "red", WARNING: "amber", INFO: "blue" };

export function DocumentStatusBadge({ status }: { status: DocumentStatus }) {
  const s = DOCUMENT[status] ?? { tone: "gray" as Tone, label: status };
  return <Badge tone={s.tone} dot>{s.label}</Badge>;
}

export function InvoiceStatusBadge({ status }: { status: InvoiceStatus }) {
  const s = INVOICE[status] ?? { tone: "gray" as Tone, label: status };
  return <Badge tone={s.tone} dot>{s.label}</Badge>;
}

export function SeverityBadge({ severity }: { severity: Severity }) {
  return <Badge tone={SEVERITY[severity] ?? "gray"}>{severity}</Badge>;
}

/** Small meter + percentage for extraction confidence (green ≥ 85, amber ≥ 70, red below). */
export function Confidence({ value }: { value: number | null | undefined }) {
  if (value === null || value === undefined) return <span className="text-xs text-slate-400">—</span>;
  const pct = Math.round(value * 100);
  const color = pct >= 85 ? "bg-emerald-500" : pct >= 70 ? "bg-amber-400" : "bg-red-500";
  return (
    <span className="inline-flex items-center gap-2 align-middle text-xs font-medium text-slate-600" title="Extraction confidence">
      <span className="h-1.5 w-12 overflow-hidden rounded-full bg-slate-100">
        <span className={cn("block h-full rounded-full", color)} style={{ width: `${pct}%` }} />
      </span>
      <span className="tabular-nums">{pct}%</span>
    </span>
  );
}
