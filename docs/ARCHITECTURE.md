# Architecture

## System overview

```mermaid
flowchart LR
    U[User / Browser<br/>Next.js frontend] -->|REST + X-API-Key| API[Spring Boot API<br/>Java 21]
    API -->|store file| FS[(Local file storage<br/>data/uploads)]
    API -->|insert document + job| DB[(PostgreSQL 17<br/>+ pg_trgm, pgvector optional)]
    W[Job worker<br/>virtual threads] -->|claim job<br/>FOR UPDATE SKIP LOCKED| DB
    W --> P[Document pipeline]
    P --> ING[Ingestion<br/>PDFBox · Tess4J · POI · Commons CSV]
    P --> EXT[Extraction<br/>column mapping · OpenAI structured output]
    P --> VAL[Validation<br/>rules · duplicates · cross-source]
    P --> IDX[Indexing<br/>OpenAI embeddings]
    EXT -->|HTTPS| OAI[OpenAI API]
    IDX -->|HTTPS| OAI
    P -->|pages, invoices, issues, events| DB
```

## Processing pipeline (one document)

```mermaid
flowchart TD
    A[Upload] --> B{Magic-byte type check}
    B -->|unsupported| X[Rejected per file, batch continues]
    B --> C[Store file + SHA-256]
    C -->|same hash exists| D[Return existing document]
    C --> E[QUEUED job]
    E --> F[PARSING]
    F -->|digital page| F1[PDF text layer]
    F -->|scanned page / image| F2[Render 300 DPI → preprocess → OCR<br/>retry with Otsu binarisation if low confidence]
    F -->|XLSX / XLS / CSV| F3[Sheets → tables]
    F1 & F2 --> G[Split pages into invoice segments]
    F3 --> H{Columns recognised?}
    H -->|yes| I[Deterministic mapping<br/>no LLM, confidence 1.0]
    H -->|no| G
    G --> J[LLM extraction per segment<br/>strict JSON schema, parallel, rate-limited]
    J --> K[Grounding check<br/>values not in source text are removed]
    I & K --> L[VALIDATING<br/>arithmetic, required fields, dates,<br/>duplicates, PDF↔PDF / PDF↔Excel]
    L --> M[(Save invoices + issues)]
    M --> N[INDEXING<br/>embeddings for semantic search]
    N --> O[COMPLETED]
    F & J -.temporary error.-> R[Retry with exponential backoff]
    F -.permanent error.-> S[FAILED with readable message]
```

## Key design decisions

| Decision | Why |
|---|---|
| **Spring Boot (Java 21)** instead of NestJS | Strong typing for financial data (`BigDecimal`), mature transactions, virtual threads for cheap parallel I/O. |
| **PostgreSQL as the only datastore** | Relational data, JSONB, full-text search, vector search (pgvector) and the job queue in one system → fewer moving parts, consistent transactions. |
| **Job queue in PostgreSQL** instead of Redis/BullMQ | Durable, retryable and auditable jobs without extra infrastructure. `SKIP LOCKED` lets several app instances share the queue safely. Can be swapped for Redis at much higher volume. |
| **Per-page text vs. OCR decision** | Mixed PDFs (some pages digital, some scanned) are common. OCR only runs where needed, which keeps a 1000-page PDF fast. |
| **Bounded parallelism** | OCR runs on a fixed pool (CPU-bound); a semaphore caps rendered page images in memory; the LLM client caps concurrent API calls. Memory and cost stay predictable. |
| **OCR in single-column mode (Tesseract PSM 4)** | The default automatic layout splits an invoice table into separate column blocks (all descriptions, then all numbers), so the LLM cannot tell which amount belongs to which row. PSM 4 keeps each row on one line. Measured effect: see `docs/EVALUATION-baseline.md` vs `docs/EVALUATION.md`. |
| **Invoice segmentation before the LLM** | A batch PDF is split into invoices ("Page 1 of N", changing invoice numbers). Each LLM call sees one invoice → better accuracy, lower cost, parallelisable. |
| **Deterministic spreadsheet mapping first** | Structured data does not need AI: exact, free and reproducible. LLM is only a fallback for unknown layouts. |
| **Strict JSON schema + grounding check** | The model must return `{value, confidence, evidence}` per field. Every value is then searched in the source text; anything not found is removed (kept only as a suggestion) and flagged. This is how "do not invent values" is enforced in code, not only in the prompt. |
| **Human-in-the-loop** | Invoices with ERROR/WARNING issues go to a review queue; corrections are audited and trigger re-validation. |
| **pgvector optional** | Vector search runs inside PostgreSQL (HNSW index) when pgvector is installed. When it is missing or blocked (Windows Smart App Control rejects unsigned DLLs), the migration stores embeddings as `real[]` and cosine similarity is computed in Java with a bounded heap. Same API, detected automatically. |
| **Hybrid search (RRF)** | Keyword search is precise for numbers and names; semantic search handles natural language. Reciprocal Rank Fusion merges both without tuning weights. |

## Database schema

```mermaid
erDiagram
    documents ||--o{ document_pages : has
    documents ||--o{ invoices : contains
    documents ||--o{ processing_jobs : queued_as
    documents ||--o{ processing_events : history
    invoices ||--o{ line_items : has
    invoices ||--o{ validation_issues : flagged_by
    invoices ||--o{ corrections : audited_by

    documents {
        uuid id PK
        text original_filename
        varchar file_type
        char sha256
        varchar status
        varchar stage
        int progress
        int invoice_count
        int review_count
    }
    document_pages {
        bigint id PK
        uuid document_id FK
        int page_number
        text text
        varchar source
        float ocr_confidence
        tsvector text_tsv
    }
    invoices {
        uuid id PK
        uuid document_id FK
        varchar status
        text invoice_number
        date invoice_date
        text supplier_name
        text customer_name
        varchar currency
        numeric subtotal
        numeric tax
        numeric total
        jsonb field_confidence
        jsonb extraction
        vector_or_real_array embedding
        tsvector search_tsv
    }
    line_items {
        bigint id PK
        uuid invoice_id FK
        int line_no
        text description
        numeric quantity
        numeric unit_price
        numeric amount
    }
    validation_issues {
        bigint id PK
        uuid invoice_id FK
        varchar code
        varchar severity
        varchar field
        text message
    }
    corrections {
        bigint id PK
        uuid invoice_id FK
        varchar field
        text old_value
        text new_value
        text corrected_by
    }
    processing_jobs {
        uuid id PK
        uuid document_id FK
        varchar status
        int attempts
        timestamptz run_after
        text last_error
    }
    processing_events {
        bigint id PK
        uuid document_id FK
        varchar stage
        varchar level
        text message
        bigint duration_ms
    }
```

Full DDL: `backend/src/main/resources/db/migration/V1__initial_schema.sql`.

## Security

- API-key authentication (`X-API-Key`), constant-time comparison.
- File type verified by magic bytes; stored under random names (no path traversal); size limits.
- Decompression-bomb guard for images; row limits for spreadsheets.
- All SQL uses bind parameters; LIKE wildcards in user input are escaped.
- Document text is passed to the LLM as data with an explicit instruction to ignore embedded instructions (prompt-injection mitigation).
- Secrets only via environment variables / git-ignored `application-local.yml`.
- Errors returned as RFC 9457 Problem Details without stack traces.

## Scaling path

| Today | At higher volume |
|---|---|
| Local disk storage | S3 / Azure Blob (only `StorageService` changes) |
| Worker inside the API process | Same JAR started as separate worker instances (the queue already supports it) |
| PostgreSQL queue | Redis / SQS if job throughput exceeds a few hundred per second |
| Tesseract | Cloud OCR (Textract, Azure Document Intelligence) behind the `OcrEngine` interface |
