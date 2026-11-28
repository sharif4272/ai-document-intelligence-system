package com.docintel.invoice;

/** How invoice fields were obtained. */
public enum ExtractionSource {
    /** Large language model reading PDF text / OCR text. */
    LLM,
    /** Deterministic column mapping from a structured spreadsheet (no AI needed). */
    SPREADSHEET
}
