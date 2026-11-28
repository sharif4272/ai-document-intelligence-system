# AI-Powered Document Intelligence System

Automates invoice processing: upload PDFs (digital or scanned), images, Excel and CSV files →
text extraction / OCR → AI field extraction → validation and cross-verification →
human review → keyword and semantic search, through a REST API and a web interface.

| Layer | Technology |
|---|---|
| Backend | Java 21, Spring Boot 3.5, virtual threads |
| Database | PostgreSQL 17 + pg_trgm (+ pgvector when available), Flyway migrations |
| Background jobs | Durable PostgreSQL job queue (`FOR UPDATE SKIP LOCKED`) |
| PDF / OCR | Apache PDFBox 3, Tesseract via Tess4J, custom image pre-processing |
| Spreadsheets | Apache POI (XLSX + XLS), Apache Commons CSV |
| AI | OpenAI Chat Completions (Structured Outputs) + Embeddings |
| Frontend | Next.js 16, React 19, TypeScript, Tailwind CSS 4 (see [frontend/](frontend/README.md)) |

Design rationale, diagrams and schema: **[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)** ·
Prompts and AI disclosure: **[docs/AI_PROMPTS.md](docs/AI_PROMPTS.md)**

---

## Features

**Document processing**
- PDF, JPG, PNG, TIFF (multi-page), XLSX, XLS (multiple sheets), CSV (auto delimiter + encoding)
- Per-page decision: text layer for digital pages, OCR for scanned pages – mixed PDFs work
- Poor image quality: grayscale, upscaling, contrast stretch, automatic retry with Otsu binarisation
- Corrupted / password-protected / empty files fail cleanly with a readable reason
- ~1000-page PDFs: streamed from disk, bounded parallel OCR, split into invoice segments

**AI extraction**
- Invoice number, date, supplier, customer, subtotal, tax, total, currency, line items
- Strict JSON schema with per-field confidence and evidence snippet
- **Grounding check:** any value not found in the document is rejected (never invented) and flagged
- Spreadsheets with recognisable columns are mapped deterministically – no LLM cost

**Validation**
- Missing fields, unparseable values, negative/zero amounts, future/implausible dates
- `subtotal + tax = total`, `Σ line items = subtotal`, `qty × unit price = amount` (with rounding tolerance)
- Duplicate invoices and **PDF↔PDF / PDF↔Excel cross-verification**
- Low confidence → manual review queue

**API & operations**
- Upload (multi-file), status/progress polling, processing timeline, results, page text, original file
- Manual corrections with audit trail and re-validation, approval
- Failed-job reprocessing, automatic retries with exponential backoff, crash recovery
- Keyword + filters, semantic (pgvector, or in-Java cosine fallback), hybrid (RRF) and raw-page full-text search
- Swagger UI at `/swagger-ui.html`

---

## Repository layout

```
ai-document-intelligence-system/
├── backend/       Spring Boot API, pipeline, tests, evaluation runner
├── frontend/      Next.js web interface
├── docs/          architecture, evaluation report, AI prompts and disclosure
├── eval/          labelled evaluation dataset
└── sample-data/   a few files to try quickly
```

---

## Setup (Windows, no Docker)

```powershell
git clone https://github.com/YOUR-USERNAME/ai-document-intelligence-system.git
cd ai-document-intelligence-system
```

### 1. Prerequisites
- **JDK 21**, **Git**, **IntelliJ IDEA** (bundles Maven) or Maven 3.9+
- **PostgreSQL 17** (EDB installer) – remember the `postgres` password
- **pgvector** extension – *optional*. Without it the app stores embeddings as `real[]` and computes
  similarity in Java. Install it for in-database vector search (steps below)
- **Node.js 20+** for the frontend
- An **OpenAI API key** (only needed for PDF/image extraction and semantic search)

### 2. pgvector on Windows (optional)
Install *Visual Studio 2022 Build Tools* with "Desktop development with C++". Then open
**x64 Native Tools Command Prompt for VS 2022 as Administrator**:

```bat
set "PGROOT=C:\Program Files\PostgreSQL\17"
cd %TEMP%
git clone --branch v0.8.0 https://github.com/pgvector/pgvector.git
cd pgvector
nmake /F Makefile.win
nmake /F Makefile.win install
```

> **Windows 11 note:** *Smart App Control* blocks unsigned DLLs such as a self-built `vector.dll`
> ("An Application Control policy has blocked this file"). The migration detects this and falls back
> automatically – no action needed.

### 3. Database
In pgAdmin or `psql -U postgres`:

```sql
CREATE DATABASE docintel;
```
Tables and extensions are created automatically by Flyway on first start.

### 4. OCR model
`backend/tessdata/eng.traineddata` (Tesseract "fast" English model, ~4 MB) is included in the repository.
For higher accuracy, replace it with the "best" model (links in `backend/tessdata/README.md`).

### 5. Configuration
Copy `backend/src/main/resources/application-local.example.yml` to `application-local.yml`
in the same folder and fill in the DB password and OpenAI key. This file is git-ignored.

Optional environment variables: `APP_API_KEY` (enables API-key auth), `OPENAI_CHAT_MODEL`.

### 6. Run the backend
IntelliJ: open the `backend` folder → run `DocIntelApplication` with active profile `local`.
Or from a terminal:

```powershell
cd backend
mvn spring-boot:run "-Dspring-boot.run.profiles=local"
```

- API: http://localhost:8080/api
- Swagger UI: http://localhost:8080/swagger-ui.html
- Health: http://localhost:8080/actuator/health

### 7. Run the frontend

```powershell
cd frontend
npm install        # first time only
npm run dev        # http://localhost:3000
```
The frontend expects the backend at http://localhost:8080 (change it in `frontend/.env.local`, see
`frontend/.env.example`). Details and a page-by-page guide: [frontend/README.md](frontend/README.md).

### 8. Tests

```powershell
cd backend
mvn test
```
Tests need no database and no API key (LLM is mocked). The real-OCR test runs only when
`tessdata/eng.traineddata` is present.

---

## Evaluation

A labelled dataset (29 files, 42 invoices: digital and scanned PDFs, PNG/JPG/TIFF scans, Excel, CSV,
corrupted files, injected errors, duplicates and PDF↔Excel pairs) and a runner that measures the live system:

Start the backend, then in IntelliJ run `EvaluationRunner`
(`backend/src/test/java/com/docintel/eval/EvaluationRunner.java` → right-click → Run).

The runner writes real metrics (field accuracy, line-item F1, validation detection, success/failure rate,
processing time per page, token usage) to [docs/EVALUATION.md](docs/EVALUATION.md). Details: [eval/README.md](eval/README.md).

---

## API overview

| Method | Path | Purpose |
|---|---|---|
| POST | `/api/documents` | Upload files (`multipart/form-data`, field `files`) → 202 |
| GET | `/api/documents` | List documents (`status`, `page`, `size`) |
| GET | `/api/documents/{id}` | Document details and counts |
| GET | `/api/documents/{id}/status` | Status, stage, progress % (for polling) |
| GET | `/api/documents/{id}/events` | Processing history |
| GET | `/api/documents/{id}/pages` | Extracted text per page |
| GET | `/api/documents/{id}/invoices` | Invoices from this document |
| GET | `/api/documents/{id}/file` | Original file |
| POST | `/api/documents/{id}/reprocess` | Run the pipeline again |
| DELETE | `/api/documents/{id}` | Delete document and results |
| GET | `/api/invoices` | Filter: `q, status, supplier, currency, dateFrom, dateTo, minTotal, maxTotal, documentId` |
| GET | `/api/invoices/{id}` | Fields, confidence, evidence, line items, issues, corrections |
| PATCH | `/api/invoices/{id}` | Manual correction (audited, re-validated) |
| POST | `/api/invoices/{id}/approve` | Approve after review |
| GET | `/api/search?q=&mode=keyword\|semantic\|hybrid` | Invoice search |
| GET | `/api/search/pages?q=` | Full-text search inside page text |
| POST | `/api/jobs/retry-failed` | Re-queue all failed documents |
| GET | `/api/stats` | Dashboard counts |

Example correction:

```json
PATCH /api/invoices/{id}
{ "fields": { "total": "1250.00", "invoice_date": "2024-03-01" }, "correctedBy": "shan" }
```

---

## Project structure

```
frontend/src/
├── app/            pages: overview, documents, invoices (review screen), search
├── components/     tables, upload, document viewer, clean invoice copy, UI building blocks
└── lib/            typed API client, polling hook, formatting

backend/src/main/java/com/docintel/
├── api/            REST controllers + DTOs
├── config/         settings, API-key filter, CORS, Swagger
├── common/         errors, money/date parsing, normalisation
├── document/       uploads, storage, document entity
├── ingestion/      PDF, OCR, image pre-processing, Excel, CSV, invoice segmentation
├── extraction/     LLM client, prompt, schema, grounding check, spreadsheet mapping
├── validation/     business rules, duplicates, cross-source verification
├── invoice/        invoice entities, corrections, approval
├── jobs/           job queue, worker, pipeline, processing history
└── search/         keyword, semantic and hybrid search, embeddings
```

## Known limitations

- Segmentation of batch PDFs is heuristic ("Page 1 of N", invoice-number changes); unusual layouts may need manual review.
- Very large Excel files are loaded into memory (POI user model); a streaming reader would be needed for 100k+ rows.
- Tesseract is good for printed text, weak for handwriting; the `OcrEngine` interface allows plugging in a cloud OCR.
- Single-node deployment; the queue design supports adding more worker instances.
- Without pgvector, semantic search scans all vectors in Java – fine for tens of thousands of invoices; install pgvector (HNSW index) beyond that.
