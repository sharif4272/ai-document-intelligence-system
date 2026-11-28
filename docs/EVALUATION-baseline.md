# Evaluation – baseline (before OCR improvements)

> First measured run, kept for comparison. Changes made afterwards: Tesseract page segmentation mode 4 (table rows stay together), OCR-tolerant segmentation markers, separator-tolerant number grounding, valid multi-page TIFF. The current results are in [EVALUATION.md](EVALUATION.md).


> Generated automatically by `EvaluationRunner` (backend/src/test/java/com/docintel/eval) from an actual run against the API.
> No number in this file is estimated.

- **Run at:** 2026-11-28T17:16:50Z  
- **API:** http://localhost:8080 · **LLM:** (as configured in the backend)  
- **Machine:** Windows 11 10.0 / 12 CPU cores / Java 21.0.10  
- **Total wall-clock time (upload → all processed):** 1.6 s

## Dataset

29 files, 42 labelled invoices (see `eval/dataset/labels.json` and `eval/README.md`):

| File | Type | Expected | Actual | Invoices (expected / extracted) | Processing time | Notes |
|---|---|---|---|---|---|---|
| digital-DMB-2025-1001.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 9.43 s |  |
| digital-BS-2024-1002.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 9.41 s |  |
| digital-BS-2025-1003.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 9.33 s |  |
| digital-ORN-2024-1004.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 4.34 s |  |
| digital-NW-2025-1005.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 5.42 s |  |
| digital-BSC-2024-1006.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 5.62 s |  |
| digital-DMB-2025-1007.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 4.15 s |  |
| digital-BSC-2024-1008.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 4.19 s |  |
| digital-NW-2025-1009.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 4.24 s |  |
| digital-BS-2024-1010.pdf | PDF | COMPLETED | COMPLETED | 1 / 1 | 4.43 s |  |
| scanned-light-BS-2025-1011.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 6.65 s | light degradation |
| scanned-medium-BSC-2024-1012.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 6.79 s | medium degradation |
| scanned-heavy-ORN-2025-1013.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 5.28 s | heavy degradation |
| scanned-light-NW-2024-1014.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 6.00 s | light degradation |
| scanned-medium-ORN-2025-1015.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 5.28 s | medium degradation |
| scanned-heavy-BS-2024-1016.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 6.37 s | heavy degradation |
| scanned-light-INV-2025-1017.jpg | JPG | COMPLETED | COMPLETED | 1 / 1 | 5.69 s | light degradation |
| scanned-medium-BSC-2024-1018.jpg | JPG | COMPLETED | COMPLETED | 1 / 1 | 6.33 s | medium degradation |
| scanned-multipage-BS-2025-1019.tif | TIFF | COMPLETED | FAILED | 1 / 0 | – |  – *Image is corrupted or unreadable: Insufficient data offsets or byte counts* |
| scanned-batch-3-invoices.pdf | PDF | COMPLETED | COMPLETED | 3 / 2 | 13.86 s | no text layer -> OCR |
| digital-batch-6-invoices.pdf | PDF | COMPLETED | COMPLETED | 6 / 6 | 14.13 s | segmentation + non-invoice page |
| invoice-register.xlsx | XLSX | COMPLETED | COMPLETED | 8 / 8 | 12.02 s | title row above header, real date cells |
| line-items-export.csv | CSV | COMPLETED | COMPLETED | 5 / 5 | 1.69 s | number only on first row of each invoice |
| scanned-copy-of-DMB-2025-1007.png | PNG | COMPLETED | COMPLETED | 1 / 1 | 5.38 s | duplicate of a digital PDF |
| corrupted.pdf | PDF | FAILED | FAILED | – | – | random bytes after a PDF header – *PDF is corrupted or unreadable: Missing root object specification in trailer.* |
| corrupted.xlsx | XLSX | FAILED | FAILED | – | – | broken ZIP container – *Spreadsheet is corrupted or unreadable: No valid entries or contents found, this is not a valid OOXML (Office Open XML) file* |
| password-protected.pdf | PDF | FAILED | FAILED | – | – | user password required – *PDF is password-protected and cannot be read* |
| empty.csv | CSV | FAILED | FAILED | – | – | no data – *CSV file is empty* |
| notes.txt | TXT | REJECTED | REJECTED | – | – | unsupported type, rejected at upload – *Unsupported or unrecognised file type: 'notes.txt'. Allowed: PDF, JPG, PNG, TIFF, XLSX, XLS, CSV* |

## Headline metrics

| Metric | Result |
|---|---|
| Document success rate (valid files completed) | 95.8% (23/24) |
| Document failure rate (valid files that failed) | 4.2% (1/24) |
| Invalid files handled correctly (failed / rejected cleanly) | 100.0% (5/5) |
| Invoices found (detection rate) | 95.2% (40/42) |
| Spurious invoices (extracted but not in ground truth) | 0 |
| **Overall field-level accuracy** | **92.9% (312/336)** |
| Line items precision / recall / F1 | 0.950 / 0.837 / **0.890** (113 matched, 135 expected, 119 extracted) |
| Injected validation problems detected | 100.0% (5/5) |
| Duplicate / cross-source cases detected | 75.0% (3/4) |
| Clean invoices flagged for review (false alarms) | 17.1% (6/35) |
| Processing time per document p50 / p95 | 5.69 s / 13.67 s |
| Processing time per page p50 / p95 | 5.42 s / 9.43 s |
| LLM tokens (prompt + completion) | 32,750 + 8,855 |

## Field-level accuracy

| Field | Accuracy |
|---|---|
| invoice_number | 95.2% (40/42) |
| invoice_date | 92.9% (39/42) |
| supplier_name | 95.2% (40/42) |
| customer_name | 90.5% (38/42) |
| currency | 95.2% (40/42) |
| subtotal | 88.1% (37/42) |
| tax | 92.9% (39/42) |
| total | 92.9% (39/42) |

### By source type

| Source | Field accuracy | Docs timed | p50 per doc | p95 per doc | p50 per page |
|---|---|---|---|---|---|
| Digital PDF | 100.0% (128/128) | 11 | 5.42 s | 11.78 s | 4.43 s |
| Scanned PDF | 50.0% (12/24) | 1 | 13.86 s | 13.86 s | 4.62 s |
| Scanned image | 85.0% (68/80) | 9 | 6.00 s | 6.73 s | 6.00 s |
| Spreadsheet | 100.0% (104/104) | 2 | 6.85 s | 11.50 s | 6.85 s |

## Validation and cross-verification

| Invoice | File | Expected issues | Detected issues | Status |
|---|---|---|---|---|
| ORN-2024-1004 | digital-ORN-2024-1004.pdf | TOTAL_MISMATCH | TOTAL_MISMATCH | NEEDS_REVIEW |
| NW-2025-1005 | digital-NW-2025-1005.pdf | LINE_ITEM_MATH | LINE_ITEM_MATH | NEEDS_REVIEW |
| ORN-2025-1013 | scanned-heavy-ORN-2025-1013.png | – | LINE_ITEM_MATH | NEEDS_REVIEW |
| NW-2024-1014 | scanned-light-NW-2024-1014.png | – | LINE_ITEM_MATH | NEEDS_REVIEW |
| ORN-2025-1015 | scanned-medium-ORN-2025-1015.png | – | UNGROUNDED_VALUE | NEEDS_REVIEW |
| NW-2024-1020 | scanned-batch-3-invoices.pdf | – | LINE_ITEMS_SUM_MISMATCH, MISSING_FIELD | NEEDS_REVIEW |
| DMB-2025-1021 | scanned-batch-3-invoices.pdf | – | MISSING_FIELD | NEEDS_REVIEW |
| BSC-2024-1026 | digital-batch-6-invoices.pdf | TOTAL_MISMATCH | TOTAL_MISMATCH | NEEDS_REVIEW |
| BS-2025-1003 | invoice-register.xlsx | TOTAL_MISMATCH | CROSS_SOURCE_MISMATCH, NO_LINE_ITEMS, TOTAL_MISMATCH | NEEDS_REVIEW |
| ORN-2024-1036 | line-items-export.csv | LINE_ITEMS_SUM_MISMATCH | LINE_ITEMS_SUM_MISMATCH | NEEDS_REVIEW |

| Pair check | Invoice | Files | Detected |
|---|---|---|---|
| CROSS_SOURCE_VERIFIED | DMB-2025-1001 | digital-DMB-2025-1001.pdf + invoice-register.xlsx | yes |
| CROSS_SOURCE_VERIFIED | BS-2024-1002 | digital-BS-2024-1002.pdf + invoice-register.xlsx | yes |
| CROSS_SOURCE_MISMATCH | BS-2025-1003 | digital-BS-2025-1003.pdf + invoice-register.xlsx | yes |
| DUPLICATE_INVOICE | DMB-2025-1007 | digital-DMB-2025-1007.pdf + scanned-copy-of-DMB-2025-1007.png | no |

False-alarm issue codes on clean invoices: `LINE_ITEMS_SUM_MISMATCH` × 2, `LINE_ITEM_MATH` × 2, `MISSING_FIELD` × 2, `TOTAL_MISMATCH` × 1, `UNGROUNDED_VALUE` × 1

## Field errors

Every field that did not match the ground truth:

| Invoice | File | Field | Expected | Extracted |
|---|---|---|---|---|
| ORN-2025-1013 | scanned-heavy-ORN-2025-1013.png | customer_name | Hooli Inc. | Hooll Inc. |
| ORN-2025-1015 | scanned-medium-ORN-2025-1015.png | customer_name | Hooli Inc. | Hoolij Inc. |
| BS-2025-1019 | scanned-multipage-BS-2025-1019.tif | *(invoice not found)* | | |
| NW-2024-1020 | scanned-batch-3-invoices.pdf | subtotal | 21643.34 | null |
| NW-2024-1020 | scanned-batch-3-invoices.pdf | tax | 0.00 | null |
| DMB-2025-1021 | scanned-batch-3-invoices.pdf | subtotal | 1426.04 | null |
| DMB-2025-1021 | scanned-batch-3-invoices.pdf | total | 1568.64 | null |
| DMB-2024-1022 | scanned-batch-3-invoices.pdf | *(invoice not found)* | | |
| DMB-2025-1007 | scanned-copy-of-DMB-2025-1007.png | invoice_date | 2024-09-21 | 2024-09-28 |
| DMB-2025-1007 | scanned-copy-of-DMB-2025-1007.png | subtotal | 2342.31 | 285.1100 |

## Method

- Ground truth is the exact value printed on each synthetic document (`eval/dataset/labels.json`).
- Extracted invoices are matched to ground truth by normalised invoice number, otherwise by start page.
- Amounts are correct within ±0.01; dates must be the same calendar day; invoice numbers are compared ignoring punctuation; names ignoring case and punctuation. A missing value counts as wrong.
- Line items match when the amount is equal (±0.01) and at least 60 % of description words overlap.
- Processing time is the pipeline duration recorded by the backend (parse → extract → validate → index), excluding queue waiting time; documents are processed concurrently.
- Duplicate / cross-source checks are recorded on whichever copy is processed second, so a pair counts as detected when either copy carries the expected issue.
