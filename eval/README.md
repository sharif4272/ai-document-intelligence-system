# Evaluation

Measures the running system against a labelled dataset and writes real metrics to
[`docs/EVALUATION.md`](../docs/EVALUATION.md).

## Dataset (`eval/dataset/`)

29 files, 42 labelled invoices. Ground truth = the exact values printed on each document (`labels.json`).
The files are synthetic (fictional companies), generated once with a fixed random seed and committed as
static test fixtures.

| Files | Tests |
|---|---|
| 10 digital PDFs | PDF text extraction + LLM; one with a wrong total, one with a line-item maths error |
| 6 PNG + 2 JPG "scans" (light / medium / heavy noise, blur, rotation) | OCR quality handling |
| 1 multi-page TIFF (one 2-page invoice) | multi-frame images |
| 1 scanned PDF with 3 invoices (no text layer) | PDF → image → OCR, segmentation |
| 1 digital PDF with 6 invoices (two of them 2 pages) + a terms page | invoice segmentation, non-invoice pages |
| 1 Excel register (title row, real date cells); 3 rows repeat PDF invoices | deterministic mapping, PDF↔Excel cross-verification |
| 1 CSV line-item export (number only on first row); one wrong subtotal | grouping line rows, sum validation |
| 1 scanned copy of a digital PDF invoice | duplicate detection |
| corrupted PDF, corrupted XLSX, password-protected PDF, empty CSV, `.txt` file | failure handling |

## Run

1. Start the backend (with an OpenAI key configured).
2. In IntelliJ open `backend/src/test/java/com/docintel/eval/EvaluationRunner.java` and click the green ▶
   next to the class → **Run 'EvaluationRunner.main()'**.

Optional program arguments (Run → Edit Configurations → Program arguments):

```
--api http://localhost:8080 --api-key YOUR_APP_API_KEY --model gpt-4o-mini --reprocess
```

`--reprocess` processes files again that were uploaded in an earlier run (otherwise the earlier results
are reused, because identical files are recognised by their SHA-256 hash).

The runner uses only the JDK (HttpClient + a small JSON helper). It is not a unit test, so `mvn test`
does not run it.

Outputs:
- `docs/EVALUATION.md` – report with all metrics and every field error
- `eval/output/results.json` – per-invoice comparison (git-ignored)

## Metrics

| Metric | Definition |
|---|---|
| Field accuracy | correct values / labelled values, per field and overall (missing = wrong) |
| Invoice detection | labelled invoices that were extracted |
| Line items P / R / F1 | lines matched by amount (±0.01) and ≥ 60 % description word overlap |
| Validation detection | injected problems that produced the expected issue code |
| Duplicate / cross-source | labelled pairs where the expected issue was raised |
| False alarms | clean invoices that were still sent to review |
| Success / failure rate | valid files completed / failed; invalid files rejected cleanly |
| Processing time | backend pipeline duration per document and per page (p50 / p95) |
| Token usage | LLM prompt + completion tokens, for cost estimation |
