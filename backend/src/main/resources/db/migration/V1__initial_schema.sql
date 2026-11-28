-- =====================================================================
--  V1 – Initial schema for the Document Intelligence System
--
--  documents ──< document_pages            (raw text per page / sheet)
--      │
--      ├──< invoices ──< line_items         (structured extraction result)
--      │        ├──< validation_issues      (rule violations, review flags)
--      │        └──< corrections            (audit trail of manual edits)
--      │
--      ├──< processing_jobs                 (durable background job queue)
--      └──< processing_events               (processing history / timeline)
-- =====================================================================

CREATE EXTENSION IF NOT EXISTS pg_trgm;   -- trigram: fuzzy supplier matching
-- pgvector is optional: see section 6 at the end of this file.

-- ---------------------------------------------------------------------
-- 1. Uploaded files
-- ---------------------------------------------------------------------
CREATE TABLE documents (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    original_filename TEXT        NOT NULL,
    stored_path       TEXT        NOT NULL,
    content_type      TEXT,
    file_type         VARCHAR(20) NOT NULL,              -- PDF, JPG, PNG, TIFF, XLSX, XLS, CSV
    size_bytes        BIGINT      NOT NULL,
    sha256            CHAR(64)    NOT NULL,              -- exact-duplicate upload detection
    status            VARCHAR(20) NOT NULL,              -- QUEUED, PROCESSING, COMPLETED, FAILED
    stage             VARCHAR(40),                       -- current pipeline step (for progress UI)
    progress          INT         NOT NULL DEFAULT 0,    -- 0..100
    page_count        INT,
    invoice_count     INT         NOT NULL DEFAULT 0,
    review_count      INT         NOT NULL DEFAULT 0,    -- invoices needing manual review
    error_message     TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT now(),
    processed_at      TIMESTAMPTZ
);
CREATE INDEX idx_documents_sha256     ON documents (sha256);
CREATE INDEX idx_documents_status     ON documents (status);
CREATE INDEX idx_documents_created_at ON documents (created_at DESC);

-- ---------------------------------------------------------------------
-- 2. Extracted raw text, one row per PDF page / image / spreadsheet sheet
-- ---------------------------------------------------------------------
CREATE TABLE document_pages (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id    UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    page_number    INT         NOT NULL,
    text           TEXT        NOT NULL DEFAULT '',
    source         VARCHAR(20) NOT NULL,                 -- TEXT_LAYER, OCR, SPREADSHEET
    ocr_confidence DOUBLE PRECISION,                     -- 0..100, only for OCR pages
    text_tsv       TSVECTOR GENERATED ALWAYS AS (to_tsvector('simple', coalesce(text, ''))) STORED,
    UNIQUE (document_id, page_number)
);
CREATE INDEX idx_pages_tsv ON document_pages USING GIN (text_tsv);

-- ---------------------------------------------------------------------
-- 3. Structured invoices (a single PDF can contain many invoices)
-- ---------------------------------------------------------------------
CREATE TABLE invoices (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id         UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    sequence_no         INT         NOT NULL,            -- order inside the document
    page_from           INT,
    page_to             INT,
    extraction_source   VARCHAR(20) NOT NULL,            -- LLM or SPREADSHEET (deterministic)
    status              VARCHAR(20) NOT NULL,            -- VALIDATED, NEEDS_REVIEW, APPROVED

    invoice_number      TEXT,
    invoice_number_norm TEXT,                            -- upper-case, no spaces/dashes: for duplicates
    invoice_date        DATE,
    supplier_name       TEXT,
    supplier_norm       TEXT,
    customer_name       TEXT,
    currency            VARCHAR(10),
    subtotal            NUMERIC(18, 4),
    tax                 NUMERIC(18, 4),
    total               NUMERIC(18, 4),

    overall_confidence  DOUBLE PRECISION,                -- 0..1
    field_confidence    JSONB,                           -- {"total": 0.98, "tax": 0.4, ...}
    extraction          JSONB,                           -- full raw model output incl. evidence
    source_text         TEXT,                            -- text the invoice was extracted from
    -- "embedding" (semantic search vector) is added in section 6

    search_tsv TSVECTOR GENERATED ALWAYS AS (
        to_tsvector('simple',
            coalesce(invoice_number, '') || ' ' || coalesce(supplier_name, '') || ' ' ||
            coalesce(customer_name, '')  || ' ' || coalesce(source_text, ''))
    ) STORED,

    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    reviewed_at         TIMESTAMPTZ
);
CREATE INDEX idx_invoices_document   ON invoices (document_id);
CREATE INDEX idx_invoices_status     ON invoices (status);
CREATE INDEX idx_invoices_date       ON invoices (invoice_date);
CREATE INDEX idx_invoices_dup_key    ON invoices (invoice_number_norm, supplier_norm);
CREATE INDEX idx_invoices_tsv        ON invoices USING GIN (search_tsv);
CREATE INDEX idx_invoices_supplier   ON invoices USING GIN (supplier_name gin_trgm_ops);

CREATE TABLE line_items (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id  UUID NOT NULL REFERENCES invoices (id) ON DELETE CASCADE,
    line_no     INT  NOT NULL,
    description TEXT,
    quantity    NUMERIC(18, 4),
    unit_price  NUMERIC(18, 4),
    amount      NUMERIC(18, 4)
);
CREATE INDEX idx_line_items_invoice ON line_items (invoice_id);

-- ---------------------------------------------------------------------
-- 4. Validation results and manual corrections
-- ---------------------------------------------------------------------
CREATE TABLE validation_issues (
    id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id UUID        NOT NULL REFERENCES invoices (id) ON DELETE CASCADE,
    code       VARCHAR(50) NOT NULL,                     -- e.g. TOTAL_MISMATCH, DUPLICATE_INVOICE
    severity   VARCHAR(10) NOT NULL,                     -- ERROR, WARNING, INFO
    field      VARCHAR(50),
    message    TEXT        NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_issues_invoice ON validation_issues (invoice_id);

CREATE TABLE corrections (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    invoice_id   UUID        NOT NULL REFERENCES invoices (id) ON DELETE CASCADE,
    field        VARCHAR(50) NOT NULL,
    old_value    TEXT,
    new_value    TEXT,
    corrected_by TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_corrections_invoice ON corrections (invoice_id);

-- ---------------------------------------------------------------------
-- 5. Background processing: durable job queue + history
-- ---------------------------------------------------------------------
CREATE TABLE processing_jobs (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    document_id  UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    status       VARCHAR(20) NOT NULL,                   -- QUEUED, RUNNING, SUCCEEDED, FAILED
    attempts     INT         NOT NULL DEFAULT 0,
    max_attempts INT         NOT NULL DEFAULT 3,
    run_after    TIMESTAMPTZ NOT NULL DEFAULT now(),     -- used for retry backoff
    locked_by    TEXT,
    locked_at    TIMESTAMPTZ,
    last_error   TEXT,
    created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    finished_at  TIMESTAMPTZ
);
-- Partial index: the worker only ever looks for runnable jobs.
CREATE INDEX idx_jobs_runnable ON processing_jobs (run_after) WHERE status = 'QUEUED';
CREATE INDEX idx_jobs_document ON processing_jobs (document_id);

CREATE TABLE processing_events (
    id          BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id UUID        NOT NULL REFERENCES documents (id) ON DELETE CASCADE,
    stage       VARCHAR(40) NOT NULL,
    level       VARCHAR(10) NOT NULL,                    -- INFO, WARN, ERROR
    message     TEXT        NOT NULL,
    duration_ms BIGINT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_events_document ON processing_events (document_id, created_at);

-- ---------------------------------------------------------------------
-- 6. Semantic search vector
--    With pgvector : embedding VECTOR(1536) + HNSW index (similarity search inside PostgreSQL)
--    Without it    : embedding REAL[]; cosine similarity is computed in Java (EmbeddingService)
--    pgvector may be missing or blocked (e.g. Windows Smart App Control rejects unsigned DLLs),
--    so the attempt runs in a sub-transaction and falls back instead of failing the migration.
-- ---------------------------------------------------------------------
DO $$
BEGIN
    BEGIN
        CREATE EXTENSION IF NOT EXISTS vector;
        EXECUTE 'ALTER TABLE invoices ADD COLUMN embedding vector(1536)';
        EXECUTE 'CREATE INDEX idx_invoices_embedding ON invoices USING hnsw (embedding vector_cosine_ops)';
        RAISE NOTICE 'pgvector enabled';
    EXCEPTION WHEN OTHERS THEN
        ALTER TABLE invoices ADD COLUMN embedding REAL[];
        RAISE NOTICE 'pgvector not available (%), embeddings stored as REAL[]', SQLERRM;
    END;
END $$;
