"use client";

import { useRef, useState, type DragEvent } from "react";
import { api, type UploadOutcome } from "@/lib/api";
import { Button, ErrorBox, FileIcon, Spinner } from "@/components/ui";
import { Icon } from "@/components/Icon";
import { typeFromName } from "@/components/FilePreview";
import { cn } from "@/lib/format";

const ACCEPT = ".pdf,.jpg,.jpeg,.png,.tif,.tiff,.xlsx,.xls,.csv";
const TYPES = ["PDF", "JPG", "PNG", "TIFF", "XLSX", "XLS", "CSV"];

/**
 * Drag & drop (or click) upload for many files at once.
 * Each file gets its own result: accepted, duplicate (already processed) or rejected with a reason.
 */
export function UploadZone({ onUploaded }: { onUploaded?: () => void }) {
  const input = useRef<HTMLInputElement>(null);
  const [dragging, setDragging] = useState(false);
  const [busy, setBusy] = useState(false);
  const [results, setResults] = useState<UploadOutcome[]>([]);
  const [error, setError] = useState<string | null>(null);

  async function upload(files: File[]) {
    if (files.length === 0) return;
    setBusy(true);
    setError(null);
    try {
      setResults(await api.upload(files));
      onUploaded?.();
    } catch (e) {
      setError(e instanceof Error ? e.message : String(e));
    } finally {
      setBusy(false);
      if (input.current) input.current.value = "";
    }
  }

  function onDrop(e: DragEvent) {
    e.preventDefault();
    setDragging(false);
    upload(Array.from(e.dataTransfer.files));
  }

  return (
    <div className="space-y-3">
      <div
        onDragOver={(e) => {
          e.preventDefault();
          setDragging(true);
        }}
        onDragLeave={() => setDragging(false)}
        onDrop={onDrop}
        onClick={() => !busy && input.current?.click()}
        className={cn(
          "group flex cursor-pointer flex-col items-center justify-center rounded-xl border-2 border-dashed px-6 py-9 text-center transition-colors",
          dragging ? "border-brand-500 bg-brand-50" : "border-stone-300 bg-sand-50 hover:border-brand-300 hover:bg-brand-50/50",
        )}
      >
        <span className={cn("mb-4 grid h-12 w-12 place-items-center rounded-xl bg-brand-600 text-white transition-transform", dragging ? "scale-110" : "group-hover:-translate-y-0.5")}>
          {busy ? <Spinner className="h-5 w-5 border-white/40 border-t-white" /> : <Icon name="cloudUpload" className="h-6 w-6" strokeWidth={1.8} />}
        </span>
        <p className="text-sm font-semibold text-slate-800">
          {busy ? "Uploading…" : dragging ? "Release to upload" : <>Drop files here or <span className="text-brand-600 underline underline-offset-2">choose files</span></>}
        </p>
        <p className="mt-1 text-xs text-slate-500">Several files at once · max. 200 MB each</p>
        <div className="mt-4 flex flex-wrap justify-center gap-1.5">
          {TYPES.map((t) => (
            <span key={t} className="rounded bg-white px-1.5 py-0.5 text-[10px] font-semibold tracking-wide text-slate-500 ring-1 ring-stone-200">{t}</span>
          ))}
        </div>
        <input
          ref={input}
          type="file"
          multiple
          accept={ACCEPT}
          className="hidden"
          onChange={(e) => upload(Array.from(e.target.files ?? []))}
        />
      </div>

      {error && <ErrorBox message={error} />}

      {results.length > 0 && (
        <div className="overflow-hidden rounded-lg border border-stone-200 bg-white">
          <div className="flex items-center justify-between border-b border-stone-200 bg-sand-50 px-4 py-2">
            <span className="text-xs font-semibold text-slate-600">{results.length} file(s) uploaded</span>
            <Button variant="ghost" size="sm" onClick={() => setResults([])}>Clear</Button>
          </div>
          <ul className="max-h-64 divide-y divide-stone-100 overflow-y-auto text-sm">
            {results.map((r, i) => (
              <li key={i} className="flex items-center gap-3 px-4 py-2.5">
                <FileIcon type={typeFromName(r.fileName)} className="h-8 w-8" />
                <span className="min-w-0 flex-1">
                  <span className="block truncate font-medium text-slate-700">{r.fileName}</span>
                  {r.error ? (
                    <span className="block text-xs text-red-600">{r.error}</span>
                  ) : r.duplicate ? (
                    <span className="block text-xs text-amber-700">Already uploaded, showing the earlier result</span>
                  ) : (
                    <span className="block text-xs text-emerald-700">Queued for processing</span>
                  )}
                </span>
              </li>
            ))}
          </ul>
        </div>
      )}
    </div>
  );
}
