"use client";

import { useState } from "react";
import { api, type DocumentDto, type PageResult } from "@/lib/api";
import { usePolling } from "@/lib/usePolling";
import { Button, Card, ErrorBox, Loading, PageHeader, Pagination, Segmented } from "@/components/ui";
import { DocumentsTable, isActive } from "@/components/DocumentsTable";
import { UploadZone } from "@/components/UploadZone";

const FILTERS = [
  { value: "", label: "All" },
  { value: "PROCESSING", label: "Processing" },
  { value: "QUEUED", label: "Queued" },
  { value: "COMPLETED", label: "Completed" },
  { value: "FAILED", label: "Failed" },
];
const PAGE_SIZE = 20;

/** All uploaded documents with status filter and paging. */
export default function DocumentsPage() {
  const [status, setStatus] = useState("");
  const [page, setPage] = useState(0);
  const [showUpload, setShowUpload] = useState(false);

  const docs = usePolling<PageResult<DocumentDto>>(
    () => api.listDocuments(page, PAGE_SIZE, status || undefined),
    (d) => isActive(d?.items),
    { activeMs: 2000, idleMs: 20000, deps: [status, page] },
  );
  const total = docs.data?.total ?? 0;
  const pages = Math.max(1, Math.ceil(total / PAGE_SIZE));

  return (
    <>
      <PageHeader
        title="Documents"
        subtitle={`${total} document(s) · open a file to see its invoices, history and text`}
        actions={
          <Button icon={showUpload ? "x" : "upload"} variant={showUpload ? "secondary" : "primary"} onClick={() => setShowUpload((v) => !v)}>
            {showUpload ? "Close" : "Upload files"}
          </Button>
        }
      />

      {showUpload && (
        <Card className="mb-6"><UploadZone onUploaded={docs.restart} /></Card>
      )}

      <Segmented className="mb-5" options={FILTERS} value={status} onChange={(v) => { setStatus(v); setPage(0); }} />

      {docs.error && <div className="mb-4"><ErrorBox message={docs.error} /></div>}

      <Card padded={false}>
        {docs.loading ? <Loading /> : <DocumentsTable documents={docs.data?.items ?? []} />}
        <Pagination page={page} pages={pages} onChange={setPage} />
      </Card>
    </>
  );
}
