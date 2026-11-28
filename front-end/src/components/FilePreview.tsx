import { api } from "@/lib/api";
import { Empty } from "@/components/ui";

/**
 * Shows the original uploaded file. PDFs and common images are rendered by the browser;
 * TIFF and spreadsheets cannot be displayed natively, so a download link is offered instead.
 */
export function FilePreview({ documentId, fileName, fileType, className = "h-[75vh]" }: {
  documentId: string;
  fileName: string;
  fileType: string;
  className?: string;
}) {
  const url = api.fileUrl(documentId);
  const type = fileType.toUpperCase();
  if (type === "PDF") {
    return <iframe src={url} title={fileName} className={`w-full rounded-lg border border-stone-200 bg-sand-50 ${className}`} />;
  }
  if (type === "PNG" || type === "JPG" || type === "JPEG") {
    return (
      <div className="flex justify-center rounded-lg bg-sand-100 p-4">
        {/* eslint-disable-next-line @next/next/no-img-element */}
        <img src={url} alt={fileName} className="max-h-[72vh] w-auto rounded bg-white shadow-lift" />
      </div>
    );
  }
  return (
    <Empty icon="download">
      This file type cannot be previewed in the browser.
      <div className="mt-3">
        <a href={url} className="inline-flex items-center gap-1.5 rounded-lg bg-brand-600 px-4 py-2 text-sm font-medium text-white hover:bg-brand-700">
          Download {fileName}
        </a>
      </div>
    </Empty>
  );
}

/** "invoice.pdf" → "PDF" */
export function typeFromName(fileName: string | null | undefined): string {
  const ext = fileName?.split(".").pop() ?? "";
  return ext.toUpperCase();
}
