/**
 * Typed client for the Spring Boot REST API.
 * All shapes mirror backend/src/main/java/com/docintel/api/dto/Dtos.java.
 */

export const API_URL = (process.env.NEXT_PUBLIC_API_URL ?? "http://localhost:8080").replace(/\/$/, "");
const API_KEY = process.env.NEXT_PUBLIC_API_KEY ?? "";

// ---------------------------------------------------------------- types

export type DocumentStatus = "QUEUED" | "PROCESSING" | "COMPLETED" | "FAILED";
export type InvoiceStatus = "VALIDATED" | "NEEDS_REVIEW" | "APPROVED";
export type Severity = "ERROR" | "WARNING" | "INFO";

export interface DocumentDto {
  id: string;
  fileName: string;
  fileType: string;
  sizeBytes: number;
  status: DocumentStatus;
  stage: string | null;
  progress: number;
  pageCount: number | null;
  invoiceCount: number;
  reviewCount: number;
  errorMessage: string | null;
  createdAt: string;
  updatedAt: string;
  processedAt: string | null;
}

export interface UploadOutcome {
  documentId: string | null;
  fileName: string;
  status: DocumentStatus | null;
  duplicate: boolean;
  error: string | null;
}

export interface ProcessingEvent {
  stage: string;
  level: "INFO" | "WARN" | "ERROR";
  message: string;
  durationMs: number | null;
  createdAt: string;
}

export interface PageDto {
  pageNumber: number;
  source: "TEXT_LAYER" | "OCR" | "SPREADSHEET";
  ocrConfidence: number | null;
  text: string;
}

export interface InvoiceSummary {
  id: string;
  documentId: string;
  fileName: string;
  invoiceNumber: string | null;
  invoiceDate: string | null;
  supplierName: string | null;
  customerName: string | null;
  currency: string | null;
  subtotal: number | null;
  tax: number | null;
  total: number | null;
  status: InvoiceStatus;
  overallConfidence: number | null;
  issueCount: number;
  pageFrom: number | null;
  pageTo: number | null;
  extractionSource: "LLM" | "SPREADSHEET";
  score: number | null;
}

export interface LineItem {
  lineNo?: number | null;
  description: string | null;
  quantity: number | null;
  unitPrice: number | null;
  amount: number | null;
}

export interface Issue {
  code: string;
  severity: Severity;
  field: string | null;
  message: string;
}

export interface Correction {
  field: string;
  oldValue: string | null;
  newValue: string | null;
  correctedBy: string | null;
  createdAt: string;
}

export interface InvoiceDetail {
  id: string;
  documentId: string;
  fileName: string | null;
  sequenceNo: number;
  pageFrom: number | null;
  pageTo: number | null;
  extractionSource: "LLM" | "SPREADSHEET";
  status: InvoiceStatus;
  invoiceNumber: string | null;
  invoiceDate: string | null;
  supplierName: string | null;
  customerName: string | null;
  currency: string | null;
  subtotal: number | null;
  tax: number | null;
  total: number | null;
  overallConfidence: number | null;
  fieldConfidence: Record<string, number> | null;
  evidence: Record<string, string> | null;
  suggestions: Record<string, string> | null;
  lineItems: LineItem[];
  issues: Issue[];
  corrections: Correction[];
  sourceText: string | null;
  createdAt: string;
  updatedAt: string;
  reviewedAt: string | null;
}

export interface PageResult<T> {
  items: T[];
  page: number;
  size: number;
  total: number;
}

export interface PageHit {
  documentId: string;
  fileName: string;
  pageNumber: number;
  snippet: string;
  score: number;
}

export interface Stats {
  documentsByStatus: Record<string, number>;
  invoicesByStatus: Record<string, number>;
  queuedJobs: number;
  runningJobs: number;
  failedJobs: number;
}

export interface InvoiceFilter {
  q?: string;
  status?: string;
  supplier?: string;
  currency?: string;
  dateFrom?: string;
  dateTo?: string;
  minTotal?: string;
  maxTotal?: string;
  page?: number;
  size?: number;
}

export type SearchMode = "keyword" | "semantic" | "hybrid";

// ---------------------------------------------------------------- core fetch

/** Error carrying the RFC 9457 "detail" text from the backend. */
export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message);
  }
}

async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const headers = new Headers(init.headers);
  if (API_KEY) headers.set("X-API-Key", API_KEY);

  let response: Response;
  try {
    response = await fetch(`${API_URL}${path}`, { ...init, headers, cache: "no-store" });
  } catch {
    throw new ApiError(0, `Cannot reach the backend at ${API_URL}. Is the Spring Boot app running?`);
  }

  if (!response.ok) {
    let detail = `${response.status} ${response.statusText}`;
    try {
      const body = await response.json();
      detail = body.detail ?? body.title ?? detail;
    } catch {
      /* body was not JSON */
    }
    throw new ApiError(response.status, detail);
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

function query(params: Record<string, string | number | undefined | null>): string {
  const qs = new URLSearchParams();
  Object.entries(params).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== "") qs.set(k, String(v));
  });
  const s = qs.toString();
  return s ? `?${s}` : "";
}

// ---------------------------------------------------------------- endpoints

export const api = {
  upload(files: File[]): Promise<UploadOutcome[]> {
    const form = new FormData();
    files.forEach((f) => form.append("files", f));
    return request("/api/documents", { method: "POST", body: form });
  },

  listDocuments(page = 0, size = 20, status?: string): Promise<PageResult<DocumentDto>> {
    return request(`/api/documents${query({ page, size, status })}`);
  },

  getDocument: (id: string) => request<DocumentDto>(`/api/documents/${id}`),
  getEvents: (id: string) => request<ProcessingEvent[]>(`/api/documents/${id}/events`),
  getPages: (id: string) => request<PageDto[]>(`/api/documents/${id}/pages`),
  getDocumentInvoices: (id: string) => request<PageResult<InvoiceSummary>>(`/api/documents/${id}/invoices`),
  reprocess: (id: string) => request<DocumentDto>(`/api/documents/${id}/reprocess`, { method: "POST" }),
  deleteDocument: (id: string) => request<void>(`/api/documents/${id}`, { method: "DELETE" }),

  /** URL for <iframe>/<img>; the API key goes in the query string because browsers cannot add headers there. */
  fileUrl: (id: string) => `${API_URL}/api/documents/${id}/file${API_KEY ? `?apiKey=${encodeURIComponent(API_KEY)}` : ""}`,

  listInvoices(filter: InvoiceFilter): Promise<PageResult<InvoiceSummary>> {
    return request(`/api/invoices${query({ ...filter })}`);
  },

  getInvoice: (id: string) => request<InvoiceDetail>(`/api/invoices/${id}`),

  correctInvoice(id: string, fields: Record<string, string>, lineItems: LineItem[] | null, correctedBy: string) {
    return request<InvoiceDetail>(`/api/invoices/${id}`, {
      method: "PATCH",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ fields, lineItems, correctedBy }),
    });
  },

  approveInvoice(id: string, reviewedBy: string) {
    return request<InvoiceDetail>(`/api/invoices/${id}/approve`, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ reviewedBy }),
    });
  },

  search: (q: string, mode: SearchMode, limit = 20) =>
    request<InvoiceSummary[]>(`/api/search${query({ q, mode, limit })}`),

  searchPages: (q: string, limit = 20) => request<PageHit[]>(`/api/search/pages${query({ q, limit })}`),

  stats: () => request<Stats>("/api/stats"),

  retryFailed: () => request<{ requeued: number }>("/api/jobs/retry-failed", { method: "POST" }),
};
