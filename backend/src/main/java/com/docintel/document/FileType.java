package com.docintel.document;

/** File formats the system accepts. Detected from the file's magic bytes, not only its extension. */
public enum FileType {
    PDF, JPG, PNG, TIFF, XLSX, XLS, CSV;

    public boolean isImage() {
        return this == JPG || this == PNG || this == TIFF;
    }

    public boolean isSpreadsheet() {
        return this == XLSX || this == XLS || this == CSV;
    }
}
