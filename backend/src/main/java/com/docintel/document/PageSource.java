package com.docintel.document;

/** How the text of a page was obtained. */
public enum PageSource {
    /** Embedded text layer of a digital PDF (fast and exact). */
    TEXT_LAYER,
    /** Optical character recognition on a scanned page or image. */
    OCR,
    /** Rendered from a spreadsheet sheet / CSV file. */
    SPREADSHEET
}
