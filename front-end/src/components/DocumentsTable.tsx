"use client";

import Link from "next/link";
import type { DocumentDto } from "@/lib/api";
import { DocumentStatusBadge } from "@/components/StatusBadge";
import { Empty, FileIcon, ProgressBar } from "@/components/ui";
import { cn, dateTime, fileSize } from "@/lib/format";

export const STAGE_LABEL: Record<string, string> = {
  QUEUED: "Waiting in queue",
  PARSING: "Reading file / OCR",
  EXTRACTING: "Extracting fields",
  VALIDATING: "Running checks",
  INDEXING: "Indexing for search",
  RETRY_SCHEDULED: "Retry scheduled",
  COMPLETED: "Done",
  FAILED: "Failed",
};

/** Document list with live progress for files that are still being processed. */
export function DocumentsTable({ documents, compact = false }: { documents: DocumentDto[]; compact?: boolean }) {
  if (documents.length === 0) {
    return <Empty icon="cloudUpload">No documents yet. Upload a file to get started.</Empty>;
  }
  return (
    <div className="overflow-x-auto">
      <table className="w-full text-sm">
        <thead className="table-head">
          <tr>
            <th>File</th>
            <th>Status</th>
            <th>Progress</th>
            <th className="text-right!">Invoices</th>
            {!compact && <th className="text-right!">Review</th>}
            {!compact && <th>Uploaded</th>}
          </tr>
        </thead>
        <tbody className="table-body divide-y divide-stone-100">
          {documents.map((d) => {
            const running = d.status === "PROCESSING" || d.status === "QUEUED";
            return (
              <tr key={d.id} className="group transition-colors hover:bg-sand-50">
                <td className="max-w-xs">
                  <Link href={`/documents/${d.id}`} className="flex items-center gap-3">
                    <FileIcon type={d.fileType} className="h-9 w-9" />
                    <span className="min-w-0">
                      <span className="block truncate font-medium text-slate-800 group-hover:text-brand-700">{d.fileName}</span>
                      <span className="block text-xs text-slate-500">
                        {d.fileType} · {fileSize(d.sizeBytes)}
                        {d.pageCount ? ` · ${d.pageCount} page${d.pageCount > 1 ? "s" : ""}` : ""}
                      </span>
                    </span>
                  </Link>
                </td>
                <td><DocumentStatusBadge status={d.status} /></td>
                <td className={compact ? "w-40" : "w-56"}>
                  {d.status === "FAILED" ? (
                    <span className="line-clamp-2 text-xs text-red-600" title={d.errorMessage ?? ""}>{d.errorMessage}</span>
                  ) : (
                    <div className="space-y-1.5">
                      <ProgressBar value={d.progress} tone={d.status === "COMPLETED" ? "green" : "indigo"} active={running} />
                      <div className="flex justify-between text-xs text-slate-500">
                        <span className="truncate pr-2">{STAGE_LABEL[d.stage ?? ""] ?? d.stage}</span>
                        <span className="tabular-nums">{d.progress}%</span>
                      </div>
                    </div>
                  )}
                </td>
                <td className="text-right font-medium whitespace-nowrap tabular-nums text-slate-700">
                  {d.invoiceCount}
                  {/* compact mode has no Review column, so show the count here */}
                  {compact && d.reviewCount > 0 && (
                    <span className="ml-2 rounded-full bg-amber-50 px-2 py-0.5 text-xs font-semibold text-amber-700 ring-1 ring-amber-200" title="Invoices that need review">
                      {d.reviewCount} to review
                    </span>
                  )}
                </td>
                {!compact && (
                  <td className="text-right tabular-nums">
                    <span className={cn(d.reviewCount > 0 ? "rounded-full bg-amber-50 px-2 py-0.5 font-semibold text-amber-700 ring-1 ring-amber-200" : "text-slate-400")}>
                      {d.reviewCount}
                    </span>
                  </td>
                )}
                {!compact && <td className="text-xs whitespace-nowrap text-slate-500">{dateTime(d.createdAt)}</td>}
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

export function isActive(documents: DocumentDto[] | undefined): boolean {
  return !!documents?.some((d) => d.status === "QUEUED" || d.status === "PROCESSING");
}
