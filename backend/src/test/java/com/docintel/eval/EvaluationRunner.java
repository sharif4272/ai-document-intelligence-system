package com.docintel.eval;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.docintel.eval.Json.list;
import static com.docintel.eval.Json.obj;
import static com.docintel.eval.Json.str;

/**
 * End-to-end evaluation of the RUNNING backend against the labelled dataset in {@code eval/dataset}.
 *
 * <ol>
 *   <li>uploads every dataset file (one multipart request, like a user would)</li>
 *   <li>waits until every document is COMPLETED or FAILED</li>
 *   <li>downloads extracted invoices, line items, validation issues and processing events</li>
 *   <li>compares them with {@code eval/dataset/labels.json}</li>
 *   <li>writes {@code docs/EVALUATION.md} (report) and {@code eval/output/results.json} (details)</li>
 * </ol>
 *
 * <p>How to run: start the backend, then in IntelliJ right-click this class → Run 'EvaluationRunner.main()'.
 * Optional program arguments: {@code --api http://localhost:8080 --api-key KEY --model gpt-4o-mini --no-reprocess}
 * <p>By default every dataset file is processed again, so the report always measures the code that is running now.
 * {@code --no-reprocess} re-uses earlier results (fast, but stale after code changes).
 *
 * <p>Uses only the JDK (HttpClient + a small JSON helper), so it needs no extra dependencies and is not
 * part of the automated unit tests ({@code mvn test} does not run it).
 */
public final class EvaluationRunner {

    private static final List<String> FIELDS = List.of("invoice_number", "invoice_date", "supplier_name",
            "customer_name", "currency", "subtotal", "tax", "total");
    private static final Map<String, String> CAMEL = Map.of("invoice_number", "invoiceNumber",
            "invoice_date", "invoiceDate", "supplier_name", "supplierName", "customer_name", "customerName",
            "currency", "currency", "subtotal", "subtotal", "tax", "tax", "total", "total");
    private static final BigDecimal CENT = new BigDecimal("0.01");
    private static final Pattern TOKENS = Pattern.compile("LLM token usage: (\\d+) prompt \\+ (\\d+) completion");

    private final Api api;
    private final Path dataset;
    private final Path report;
    private final Path output;
    private final String model;
    private final int timeoutSeconds;
    private final boolean reprocess;

    private EvaluationRunner(Map<String, String> args) {
        Path root = findProjectRoot();
        this.api = new Api(args.getOrDefault("api", "http://localhost:8080"), args.get("api-key"));
        this.dataset = root.resolve("eval/dataset");
        this.output = root.resolve("eval/output");
        this.report = root.resolve("docs/EVALUATION.md");
        this.model = args.getOrDefault("model", "(as configured in the backend)");
        this.timeoutSeconds = Integer.parseInt(args.getOrDefault("timeout", "1800"));
        this.reprocess = !args.containsKey("no-reprocess");
    }

    public static void main(String[] argv) throws Exception {
        Map<String, String> args = new HashMap<>();
        for (int k = 0; k < argv.length; k++) {
            if (argv[k].startsWith("--")) {
                String key = argv[k].substring(2);
                boolean hasValue = k + 1 < argv.length && !argv[k + 1].startsWith("--");
                args.put(key, hasValue ? argv[++k] : "true");
            }
        }
        new EvaluationRunner(args).run();
    }

    /** Works whether IntelliJ starts it in the project folder or in the backend folder. */
    private static Path findProjectRoot() {
        Path dir = Path.of("").toAbsolutePath();
        for (Path p = dir; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve("eval/dataset/labels.json"))) {
                return p;
            }
        }
        throw new IllegalStateException("eval/dataset/labels.json not found above " + dir);
    }

    // ================================================================== main flow

    private void run() throws Exception {
        Map<String, Object> labels = obj(Json.parse(Files.readString(dataset.resolve("labels.json"))));
        Map<String, Map<String, Object>> docs = new LinkedHashMap<>();
        for (Object d : list(labels.get("documents"))) {
            docs.put(str(obj(d).get("file")), obj(d));
        }

        // ---------------------------------------------------------- 1. upload
        System.out.printf("Uploading %d files to %s (model: %s, reprocess: %s) ...%n",
                docs.size(), api.base, model, reprocess ? "yes" : "no");
        long started = System.currentTimeMillis();
        List<Path> files = docs.keySet().stream().map(dataset::resolve).toList();
        Map<String, String> docIds = new LinkedHashMap<>();
        int requeued = 0;
        Map<String, String> uploadErrors = new LinkedHashMap<>();
        for (Object o : list(api.upload(files))) {
            Map<String, Object> outcome = obj(o);
            String name = str(outcome.get("fileName"));
            if (outcome.get("error") != null) {
                uploadErrors.put(name, str(outcome.get("error")));
                continue;
            }
            String id = str(outcome.get("documentId"));
            docIds.put(name, id);
            if (Boolean.TRUE.equals(outcome.get("duplicate")) && reprocess) {
                try {
                    api.post("/api/documents/" + id + "/reprocess");
                    requeued++;
                } catch (RuntimeException e) {
                    System.out.println("  reprocess skipped for " + name + ": " + e.getMessage());
                }
            }
        }
        System.out.printf("  accepted %d, rejected at upload %d, re-queued for fresh processing %d%n",
                docIds.size(), uploadErrors.size(), requeued);

        // ---------------------------------------------------------- 2. wait for processing
        Set<String> pending = new HashSet<>(docIds.values());
        while (!pending.isEmpty() && System.currentTimeMillis() - started < timeoutSeconds * 1000L) {
            for (String id : List.copyOf(pending)) {
                String status = str(obj(api.get("/api/documents/" + id + "/status")).get("status"));
                if ("COMPLETED".equals(status) || "FAILED".equals(status)) {
                    pending.remove(id);
                }
            }
            System.out.printf("\r  processed %d/%d documents (%d s)", docIds.size() - pending.size(), docIds.size(),
                    (System.currentTimeMillis() - started) / 1000);
            if (!pending.isEmpty()) {
                Thread.sleep(2000);
            }
        }
        System.out.println();
        double wallClock = (System.currentTimeMillis() - started) / 1000.0;
        if (!pending.isEmpty()) {
            System.out.println("WARNING: " + pending.size() + " document(s) did not finish in time");
        }

        // ---------------------------------------------------------- 3. collect results
        List<Map<String, Object>> docResults = new ArrayList<>();
        Map<String, List<Map<String, Object>>> extractedByFile = new HashMap<>();
        long tokensPrompt = 0;
        long tokensCompletion = 0;

        for (var e : docs.entrySet()) {
            String file = e.getKey();
            Map<String, Object> label = e.getValue();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("file", file);
            entry.put("type", label.get("type"));
            entry.put("group", groupOf(label));
            entry.put("expected", label.get("expect"));
            entry.put("pages", label.get("pages"));
            entry.put("note", label.getOrDefault("note", ""));
            docResults.add(entry);

            if (uploadErrors.containsKey(file)) {
                entry.put("actual", "REJECTED");
                entry.put("error", uploadErrors.get(file));
                continue;
            }
            String id = docIds.get(file);
            Map<String, Object> doc = obj(api.get("/api/documents/" + id));
            List<Object> events = list(api.get("/api/documents/" + id + "/events"));
            entry.put("actual", doc.get("status"));
            entry.put("error", doc.get("errorMessage"));

            Double processing = null;
            for (Object ev : events) {
                Map<String, Object> event = obj(ev);
                if ("COMPLETED".equals(event.get("stage")) && event.get("durationMs") != null) {
                    processing = ((BigDecimal) event.get("durationMs")).doubleValue() / 1000;
                }
                Matcher m = TOKENS.matcher(String.valueOf(event.get("message")));
                if (m.find()) {
                    tokensPrompt += Long.parseLong(m.group(1));
                    tokensCompletion += Long.parseLong(m.group(2));
                }
            }
            entry.put("processing_s", processing);

            List<Map<String, Object>> invoices = new ArrayList<>();
            if ("COMPLETED".equals(doc.get("status"))) {
                for (Object s : list(obj(api.get("/api/documents/" + id + "/invoices")).get("items"))) {
                    invoices.add(obj(api.get("/api/invoices/" + obj(s).get("id"))));
                }
            }
            extractedByFile.put(file, invoices);
            entry.put("invoices_expected", list(label.get("invoices")).size());
            entry.put("invoices_extracted", invoices.size());
        }

        // ---------------------------------------------------------- 4. compare with ground truth
        Map<String, int[]> fieldScore = new LinkedHashMap<>();          // field -> {hits, total}
        FIELDS.forEach(f -> fieldScore.put(f, new int[2]));
        Map<String, int[]> groupScore = new TreeMap<>();                // source group -> {hits, total}
        int lineTruth = 0, lineExtracted = 0, lineMatched = 0;
        int expectedIssues = 0, detectedIssues = 0, cleanTotal = 0, cleanFlagged = 0, spurious = 0;
        Map<String, Integer> falseAlarmCodes = new TreeMap<>();
        List<Map<String, Object>> invoiceResults = new ArrayList<>();

        for (var e : docs.entrySet()) {
            String file = e.getKey();
            List<Map<String, Object>> extracted = new ArrayList<>(extractedByFile.getOrDefault(file, List.of()));
            int[] group = groupScore.computeIfAbsent(groupOf(e.getValue()), k -> new int[2]);

            for (Object t : list(e.getValue().get("invoices"))) {
                Map<String, Object> truth = obj(t);
                Map<String, Object> match = extracted.stream()
                        .filter(x -> normNumber(x.get("invoiceNumber")).equals(normNumber(truth.get("invoice_number"))))
                        .findFirst()
                        .or(() -> extracted.stream()
                                .filter(x -> truth.get("page_from") != null && Objects.equals(num(x.get("pageFrom")), num(truth.get("page_from"))))
                                .findFirst())
                        .orElse(null);
                if (match != null) {
                    extracted.remove(match);
                }

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("file", file);
                row.put("invoice_number", truth.get("invoice_number"));
                row.put("found", match != null);
                row.put("expected_issues", truth.get("expected_issues"));
                Map<String, Object> fieldRows = new LinkedHashMap<>();
                for (String f : FIELDS) {
                    Object value = match == null ? null : match.get(CAMEL.get(f));
                    boolean ok = match != null && fieldEqual(f, truth.get(f), value);
                    fieldScore.get(f)[0] += ok ? 1 : 0;
                    fieldScore.get(f)[1]++;
                    group[0] += ok ? 1 : 0;
                    group[1]++;
                    fieldRows.put(f, map("truth", truth.get(f), "extracted", value, "correct", ok));
                }
                row.put("fields", fieldRows);

                List<Object> truthLines = list(truth.get("line_items"));
                if (!truthLines.isEmpty()) {
                    List<Object> extLines = match == null ? List.of() : list(match.get("lineItems"));
                    int m = matchLines(truthLines, extLines);
                    lineTruth += truthLines.size();
                    lineExtracted += extLines.size();
                    lineMatched += m;
                    row.put("line_items", map("truth", truthLines.size(), "extracted", extLines.size(), "matched", m));
                }

                Set<String> codes = new HashSet<>();
                Set<String> serious = new HashSet<>();
                if (match != null) {
                    for (Object i : list(match.get("issues"))) {
                        String code = str(obj(i).get("code"));
                        codes.add(code);
                        String severity = str(obj(i).get("severity"));
                        if ("ERROR".equals(severity) || "WARNING".equals(severity)) {
                            serious.add(code);
                        }
                    }
                }
                row.put("issues", codes.stream().sorted().toList());
                row.put("status", match == null ? null : match.get("status"));

                List<Object> expected = list(truth.get("expected_issues"));
                for (Object code : expected) {
                    expectedIssues++;
                    detectedIssues += codes.contains(str(code)) ? 1 : 0;
                }
                if (expected.isEmpty() && match != null) {
                    cleanTotal++;
                    serious.removeAll(Set.of("CROSS_SOURCE_MISMATCH", "DUPLICATE_INVOICE")); // scored as pairs
                    if (!serious.isEmpty()) {
                        cleanFlagged++;
                        serious.forEach(c -> falseAlarmCodes.merge(c, 1, Integer::sum));
                    }
                }
                invoiceResults.add(row);
            }
            spurious += extracted.size();
        }

        // ---------------------------------------------------------- 5. duplicate / cross-source pairs
        List<Map<String, Object>> pairResults = new ArrayList<>();
        int pairsFound = 0;
        for (Object p : list(labels.get("pairs"))) {
            Map<String, Object> pair = obj(p);
            boolean hit = false;
            for (Object f : list(pair.get("files"))) {
                for (Map<String, Object> inv : extractedByFile.getOrDefault(str(f), List.of())) {
                    if (normNumber(inv.get("invoiceNumber")).equals(normNumber(pair.get("invoice_number")))) {
                        hit |= list(inv.get("issues")).stream().anyMatch(i -> Objects.equals(obj(i).get("code"), pair.get("kind")));
                    }
                }
            }
            pairsFound += hit ? 1 : 0;
            Map<String, Object> r = new LinkedHashMap<>(pair);
            r.put("detected", hit);
            pairResults.add(r);
        }

        // ---------------------------------------------------------- 6. aggregate
        List<Map<String, Object>> expectOk = docResults.stream().filter(d -> "COMPLETED".equals(d.get("expected"))).toList();
        List<Map<String, Object>> expectFail = docResults.stream().filter(d -> !"COMPLETED".equals(d.get("expected"))).toList();
        int completed = (int) expectOk.stream().filter(d -> "COMPLETED".equals(d.get("actual"))).count();
        int failHandled = (int) expectFail.stream().filter(d -> Objects.equals(d.get("actual"), d.get("expected"))).count();
        int gtInvoices = invoiceResults.size();
        int found = (int) invoiceResults.stream().filter(r -> Boolean.TRUE.equals(r.get("found"))).count();
        int hits = fieldScore.values().stream().mapToInt(a -> a[0]).sum();
        int total = fieldScore.values().stream().mapToInt(a -> a[1]).sum();
        double precision = lineExtracted == 0 ? 0 : (double) lineMatched / lineExtracted;
        double recall = lineTruth == 0 ? 0 : (double) lineMatched / lineTruth;
        double f1 = precision + recall == 0 ? 0 : 2 * precision * recall / (precision + recall);

        Map<String, List<double[]>> timing = new TreeMap<>();               // group -> {seconds, pages}
        for (Map<String, Object> d : expectOk) {
            if ("COMPLETED".equals(d.get("actual")) && d.get("processing_s") != null) {
                double pages = Math.max(1, num(d.get("pages")));
                timing.computeIfAbsent(str(d.get("group")), k -> new ArrayList<>())
                        .add(new double[]{(Double) d.get("processing_s"), pages});
            }
        }
        List<Double> docTimes = timing.values().stream().flatMap(List::stream).map(a -> a[0]).toList();
        List<Double> pageTimes = timing.values().stream().flatMap(List::stream).map(a -> a[0] / a[1]).toList();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("run_at", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        summary.put("api", api.base);
        summary.put("model", model);
        summary.put("machine", System.getProperty("os.name") + " " + System.getProperty("os.version") + " / "
                + Runtime.getRuntime().availableProcessors() + " CPU cores / Java " + System.getProperty("java.version"));
        summary.put("wall_clock_s", Math.round(wallClock * 10) / 10.0);
        summary.put("documents_completed", completed + "/" + expectOk.size());
        summary.put("failure_cases_handled", failHandled + "/" + expectFail.size());
        summary.put("invoices_found", found + "/" + gtInvoices);
        summary.put("field_accuracy", hits + "/" + total);
        summary.put("line_items_f1", f1);
        summary.put("validation_detected", detectedIssues + "/" + expectedIssues);
        summary.put("pairs_detected", pairsFound + "/" + pairResults.size());
        summary.put("tokens", map("prompt", tokensPrompt, "completion", tokensCompletion));

        Map<String, Object> results = new LinkedHashMap<>();
        results.put("summary", summary);
        results.put("documents", docResults);
        results.put("invoices", invoiceResults);
        results.put("pairs", pairResults);
        Files.createDirectories(output);
        Files.writeString(output.resolve("results.json"), Json.write(results));

        // ---------------------------------------------------------- 7. report
        StringBuilder md = new StringBuilder();
        md.append("# Evaluation report\n\n")
                .append("> Generated automatically by `EvaluationRunner` (backend/src/test/java/com/docintel/eval) ")
                .append("from an actual run against the API.\n> No number in this file is estimated.\n\n")
                .append("- **Run at:** ").append(summary.get("run_at")).append("  \n")
                .append("- **API:** ").append(api.base).append(" · **LLM:** ").append(model).append("  \n")
                .append("- **Machine:** ").append(summary.get("machine")).append("  \n")
                .append("- **Total wall-clock time (upload → all processed):** ").append(summary.get("wall_clock_s")).append(" s\n\n");

        md.append("## Dataset\n\n").append(docs.size()).append(" files, ").append(gtInvoices)
                .append(" labelled invoices (see `eval/dataset/labels.json` and `eval/README.md`):\n\n")
                .append("| File | Type | Expected | Actual | Invoices (expected / extracted) | Processing time | Notes |\n")
                .append("|---|---|---|---|---|---|---|\n");
        for (Map<String, Object> d : docResults) {
            boolean okExpected = "COMPLETED".equals(d.get("expected"));
            String inv = okExpected ? d.getOrDefault("invoices_expected", 0) + " / " + d.getOrDefault("invoices_extracted", 0) : "–";
            String note = str(d.get("note"));
            if (d.get("error") != null && !"COMPLETED".equals(d.get("actual"))) {
                note = note + " – *" + d.get("error") + "*";
            }
            md.append("| ").append(d.get("file")).append(" | ").append(d.get("type")).append(" | ").append(d.get("expected"))
                    .append(" | ").append(d.get("actual")).append(" | ").append(inv).append(" | ")
                    .append(d.get("processing_s") == null ? "–" : secs((Double) d.get("processing_s")))
                    .append(" | ").append(note).append(" |\n");
        }

        md.append("\n## Headline metrics\n\n| Metric | Result |\n|---|---|\n")
                .append(row("Document success rate (valid files completed)", pct(completed, expectOk.size())))
                .append(row("Document failure rate (valid files that failed)", pct(expectOk.size() - completed, expectOk.size())))
                .append(row("Invalid files handled correctly (failed / rejected cleanly)", pct(failHandled, expectFail.size())))
                .append(row("Invoices found (detection rate)", pct(found, gtInvoices)))
                .append(row("Spurious invoices (extracted but not in ground truth)", String.valueOf(spurious)))
                .append(row("**Overall field-level accuracy**", "**" + pct(hits, total) + "**"))
                .append(row("Line items precision / recall / F1", String.format(Locale.ROOT,
                        "%.3f / %.3f / **%.3f** (%d matched, %d expected, %d extracted)",
                        precision, recall, f1, lineMatched, lineTruth, lineExtracted)))
                .append(row("Injected validation problems detected", pct(detectedIssues, expectedIssues)))
                .append(row("Duplicate / cross-source cases detected", pct(pairsFound, pairResults.size())))
                .append(row("Clean invoices flagged for review (false alarms)", pct(cleanFlagged, cleanTotal)))
                .append(row("Processing time per document p50 / p95", secs(percentile(docTimes, .5)) + " / " + secs(percentile(docTimes, .95))))
                .append(row("Processing time per page p50 / p95", secs(percentile(pageTimes, .5)) + " / " + secs(percentile(pageTimes, .95))))
                .append(row("LLM tokens (prompt + completion)", String.format(Locale.ROOT, "%,d + %,d", tokensPrompt, tokensCompletion)));

        md.append("\n## Field-level accuracy\n\n| Field | Accuracy |\n|---|---|\n");
        fieldScore.forEach((f, a) -> md.append(row(f, pct(a[0], a[1]))));

        md.append("\n### By source type\n\n| Source | Field accuracy | Docs timed | p50 per doc | p95 per doc | p50 per page |\n")
                .append("|---|---|---|---|---|---|\n");
        groupScore.forEach((g, a) -> {
            List<double[]> t = timing.getOrDefault(g, List.of());
            md.append("| ").append(g).append(" | ").append(pct(a[0], a[1])).append(" | ").append(t.size()).append(" | ")
                    .append(secs(percentile(t.stream().map(x -> x[0]).toList(), .5))).append(" | ")
                    .append(secs(percentile(t.stream().map(x -> x[0]).toList(), .95))).append(" | ")
                    .append(secs(percentile(t.stream().map(x -> x[0] / x[1]).toList(), .5))).append(" |\n");
        });

        md.append("\n## Validation and cross-verification\n\n| Invoice | File | Expected issues | Detected issues | Status |\n|---|---|---|---|---|\n");
        for (Map<String, Object> r : invoiceResults) {
            List<Object> expected = list(r.get("expected_issues"));
            if (!expected.isEmpty() || "NEEDS_REVIEW".equals(r.get("status"))) {
                md.append("| ").append(r.get("invoice_number")).append(" | ").append(r.get("file")).append(" | ")
                        .append(expected.isEmpty() ? "–" : join(expected)).append(" | ")
                        .append(list(r.get("issues")).isEmpty() ? "–" : join(list(r.get("issues")))).append(" | ")
                        .append(r.get("status") == null ? "not found" : r.get("status")).append(" |\n");
            }
        }
        md.append("\n| Pair check | Invoice | Files | Detected |\n|---|---|---|---|\n");
        for (Map<String, Object> p : pairResults) {
            md.append("| ").append(p.get("kind")).append(" | ").append(p.get("invoice_number")).append(" | ")
                    .append(String.join(" + ", list(p.get("files")).stream().map(String::valueOf).toList()))
                    .append(" | ").append(Boolean.TRUE.equals(p.get("detected")) ? "yes" : "no").append(" |\n");
        }
        if (!falseAlarmCodes.isEmpty()) {
            md.append("\nFalse-alarm issue codes on clean invoices: ");
            md.append(String.join(", ", falseAlarmCodes.entrySet().stream().map(x -> "`" + x.getKey() + "` × " + x.getValue()).toList()));
            md.append('\n');
        }

        md.append("\n## Field errors\n\nEvery field that did not match the ground truth:\n\n")
                .append("| Invoice | File | Field | Expected | Extracted |\n|---|---|---|---|---|\n");
        int errors = 0;
        for (Map<String, Object> r : invoiceResults) {
            if (!Boolean.TRUE.equals(r.get("found"))) {
                md.append("| ").append(r.get("invoice_number")).append(" | ").append(r.get("file")).append(" | *(invoice not found)* | | |\n");
                errors++;
                continue;
            }
            for (var fe : obj(r.get("fields")).entrySet()) {
                Map<String, Object> c = obj(fe.getValue());
                if (!Boolean.TRUE.equals(c.get("correct"))) {
                    md.append("| ").append(r.get("invoice_number")).append(" | ").append(r.get("file")).append(" | ")
                            .append(fe.getKey()).append(" | ").append(c.get("truth")).append(" | ").append(c.get("extracted")).append(" |\n");
                    errors++;
                }
            }
        }
        if (errors == 0) {
            md.append("| – | – | – | – | – |\n");
        }

        md.append("""

                ## Method

                - Ground truth is the exact value printed on each synthetic document (`eval/dataset/labels.json`).
                - Extracted invoices are matched to ground truth by normalised invoice number, otherwise by start page.
                - Amounts are correct within ±0.01; dates must be the same calendar day; invoice numbers are compared \
                ignoring punctuation; names ignoring case and punctuation. A missing value counts as wrong.
                - Line items match when the amount is equal (±0.01) and at least 60 % of description words overlap.
                - Processing time is the pipeline duration recorded by the backend (parse → extract → validate → index), \
                excluding queue waiting time; documents are processed concurrently.
                - Duplicate / cross-source checks are recorded on whichever copy is processed second, so a pair counts \
                as detected when either copy carries the expected issue.
                """);
        Files.createDirectories(report.getParent());
        Files.writeString(report, md.toString());

        System.out.println();
        System.out.println("Overall field accuracy : " + pct(hits, total));
        System.out.println("Invoices found         : " + pct(found, gtInvoices));
        System.out.println("Documents completed    : " + pct(completed, expectOk.size()));
        System.out.println("Failure cases handled  : " + pct(failHandled, expectFail.size()));
        System.out.printf(Locale.ROOT, "Line items F1          : %.3f%n", f1);
        System.out.println();
        System.out.println("Report written to  " + report);
        System.out.println("Details written to " + output.resolve("results.json"));
    }

    // ================================================================== comparison helpers

    static String normText(Object v) {
        return v == null ? "" : v.toString().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    static String normNumber(Object v) {
        return v == null ? "" : v.toString().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]", "");
    }

    static BigDecimal dec(Object v) {
        if (v == null || v.toString().isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(v.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static int num(Object v) {
        BigDecimal d = dec(v);
        return d == null ? -1 : d.intValue();
    }

    static boolean fieldEqual(String field, Object truth, Object extracted) {
        if (truth == null) {
            return extracted == null;
        }
        if (extracted == null) {
            return false;
        }
        return switch (field) {
            case "subtotal", "tax", "total" -> {
                BigDecimal a = dec(truth), b = dec(extracted);
                yield a != null && b != null && a.subtract(b).abs().compareTo(CENT) <= 0;
            }
            case "invoice_number" -> normNumber(truth).equals(normNumber(extracted));
            case "invoice_date" -> truth.toString().regionMatches(0, extracted.toString(), 0, 10);
            case "currency" -> truth.toString().equalsIgnoreCase(extracted.toString());
            default -> normText(truth).equals(normText(extracted));
        };
    }

    static boolean similar(Object a, Object b) {
        Set<String> ta = new HashSet<>(Arrays.asList(normText(a).split(" ")));
        Set<String> tb = new HashSet<>(Arrays.asList(normText(b).split(" ")));
        ta.remove("");
        tb.remove("");
        if (ta.isEmpty() || tb.isEmpty()) {
            return false;
        }
        Set<String> common = new HashSet<>(ta);
        common.retainAll(tb);
        return (double) common.size() / Math.max(ta.size(), tb.size()) >= 0.6;
    }

    /** Greedy: a ground-truth line matches an extracted line with the same amount and a similar description. */
    static int matchLines(List<Object> truth, List<Object> extracted) {
        List<Object> remaining = new ArrayList<>(extracted);
        int matched = 0;
        for (Object t : truth) {
            for (Object e : remaining) {
                BigDecimal ta = dec(obj(t).get("amount")), ea = dec(obj(e).get("amount"));
                if (ta != null && ea != null && ta.subtract(ea).abs().compareTo(CENT) <= 0
                        && similar(obj(t).get("description"), obj(e).get("description"))) {
                    matched++;
                    remaining.remove(e);
                    break;
                }
            }
        }
        return matched;
    }

    static Double percentile(List<Double> values, double p) {
        if (values.isEmpty()) {
            return null;
        }
        List<Double> s = values.stream().sorted(Comparator.naturalOrder()).toList();
        double k = (s.size() - 1) * p;
        int lo = (int) k, hi = Math.min(lo + 1, s.size() - 1);
        return s.get(lo) + (s.get(hi) - s.get(lo)) * (k - lo);
    }

    private static String groupOf(Map<String, Object> label) {
        String type = str(label.get("type"));
        if ("XLSX".equals(type) || "CSV".equals(type)) {
            return "Spreadsheet";
        }
        if ("PDF".equals(type)) {
            return str(label.get("file")).startsWith("scanned") ? "Scanned PDF" : "Digital PDF";
        }
        return "Scanned image";
    }

    private static String pct(int n, int d) {
        return d == 0 ? "n/a" : String.format(Locale.ROOT, "%.1f%% (%d/%d)", 100.0 * n / d, n, d);
    }

    private static String secs(Double v) {
        return v == null ? "n/a" : String.format(Locale.ROOT, "%.2f s", v);
    }

    private static String row(String metric, String value) {
        return "| " + metric + " | " + value + " |\n";
    }

    private static String join(List<Object> values) {
        return String.join(", ", values.stream().map(String::valueOf).toList());
    }

    private static Map<String, Object> map(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int k = 0; k < kv.length; k += 2) {
            m.put((String) kv[k], kv[k + 1]);
        }
        return m;
    }

    // ================================================================== HTTP

    /** Tiny REST client on top of java.net.http. */
    private static final class Api {
        final String base;
        private final String key;
        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

        Api(String base, String key) {
            this.base = base.replaceAll("/$", "");
            this.key = key;
        }

        Object get(String path) {
            return send(builder(path).GET().build());
        }

        Object post(String path) {
            return send(builder(path).POST(HttpRequest.BodyPublishers.noBody()).build());
        }

        Object upload(List<Path> files) throws IOException {
            String boundary = "----docintel" + UUID.randomUUID().toString().replace("-", "");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            for (Path f : files) {
                String type = Files.probeContentType(f);
                body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\""
                        + f.getFileName() + "\"\r\nContent-Type: " + (type == null ? "application/octet-stream" : type)
                        + "\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                body.write(Files.readAllBytes(f));
                body.write("\r\n".getBytes(StandardCharsets.UTF_8));
            }
            body.write(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
            return send(builder("/api/documents")
                    .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
                    .build());
        }

        private HttpRequest.Builder builder(String path) {
            HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(120));
            if (key != null && !key.isBlank()) {
                b.header("X-API-Key", key);
            }
            return b;
        }

        private Object send(HttpRequest request) {
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() >= 400) {
                    throw new IllegalStateException(request.method() + " " + request.uri() + " -> HTTP "
                            + response.statusCode() + ": " + response.body());
                }
                return response.body().isBlank() ? null : Json.parse(response.body());
            } catch (IOException e) {
                throw new IllegalStateException("Cannot reach the API at " + base + " – is the backend running? (" + e + ")", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
            }
        }
    }
}
