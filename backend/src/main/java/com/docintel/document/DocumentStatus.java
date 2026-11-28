package com.docintel.document;

/** Lifecycle of an uploaded file: QUEUED → PROCESSING → COMPLETED | FAILED. */
public enum DocumentStatus {
    QUEUED, PROCESSING, COMPLETED, FAILED
}
