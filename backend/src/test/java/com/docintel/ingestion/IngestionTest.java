package com.docintel.ingestion;

import com.docintel.TestSupport;
import com.docintel.common.ProcessingException;
import com.docintel.document.FileType;
import com.docintel.document.PageSource;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Document processing: digital PDF, multi-page PDF, scanned page → OCR path, Excel with several sheets,
 * CSV variants, and failure scenarios (corrupted / encrypted / empty files).
 * OCR itself is replaced by a fake engine here; see {@link OcrIntegrationTest} for real Tesseract.
 */
class IngestionTest {

    @TempDir
    Path tmp;

    /** Fake OCR so tests are fast and do not need Tesseract installed. */
    private final AtomicInteger ocrCalls = new AtomicInteger();
    private final OcrEngine fakeOcr = image -> {
        ocrCalls.incrementAndGet();
        return new OcrEngine.OcrResult("SCANNED INVOICE TEXT", 91.0);
    };
    private final OcrService ocr = new OcrService(fakeOcr, new ImagePreprocessor(), TestSupport.props());

    // ------------------------------------------------------------------ PDF

    @Test
    void digitalPdfUsesTextLayerPerPage() throws IOException {
        File pdf = pdf("multi.pdf", "Invoice No: INV-1 Supplier ACME Ltd Total 100.00", "Invoice No: INV-2 Supplier ACME Ltd Total 200.00");

        ParsedDocument doc = new PdfParser(ocr, TestSupport.props()).parse(pdf, ProgressListener.NONE);

        assertThat(doc.pages()).hasSize(2);
        assertThat(doc.pages().get(0).source()).isEqualTo(PageSource.TEXT_LAYER);
        assertThat(doc.pages().get(1).text()).contains("INV-2");
        assertThat(ocrCalls).hasValue(0);
    }

    @Test
    void pageWithoutTextIsSentToOcr() throws IOException {
        File pdf = pdf("scanned.pdf", "Invoice No: INV-9 Supplier ACME Ltd Total 50.00", ""); // page 2 has no text layer

        ParsedDocument doc = new PdfParser(ocr, TestSupport.props()).parse(pdf, ProgressListener.NONE);

        assertThat(doc.pages().get(1).source()).isEqualTo(PageSource.OCR);
        assertThat(doc.pages().get(1).text()).isEqualTo("SCANNED INVOICE TEXT");
        assertThat(ocrCalls).hasValue(1);
    }

    @Test
    void corruptedPdfFailsPermanently() throws IOException {
        File broken = tmp.resolve("broken.pdf").toFile();
        Files.writeString(broken.toPath(), "%PDF-1.7 this is not really a pdf");

        assertThatThrownBy(() -> new PdfParser(ocr, TestSupport.props()).parse(broken, ProgressListener.NONE))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("corrupted")
                .matches(e -> !((ProcessingException) e).isRetryable());
    }

    @Test
    void passwordProtectedPdfIsReported() throws IOException {
        File pdf = tmp.resolve("secret.pdf").toFile();
        try (PDDocument doc = new PDDocument()) {
            doc.addPage(new PDPage());
            StandardProtectionPolicy policy = new StandardProtectionPolicy("owner", "user", new AccessPermission());
            doc.protect(policy);
            doc.save(pdf);
        }
        assertThatThrownBy(() -> new PdfParser(ocr, TestSupport.props()).parse(pdf, ProgressListener.NONE))
                .isInstanceOf(ProcessingException.class)
                .hasMessageContaining("password");
    }

    // ------------------------------------------------------------------ Excel / CSV

    @Test
    void excelWithMultipleSheetsAndTitleRows() throws IOException {
        File xlsx = tmp.resolve("book.xlsx").toFile();
        try (XSSFWorkbook wb = new XSSFWorkbook(); FileOutputStream out = new FileOutputStream(xlsx)) {
            var s1 = wb.createSheet("Register");
            s1.createRow(0).createCell(0).setCellValue("ACME invoice register");          // title row
            var header = s1.createRow(2);
            header.createCell(0).setCellValue("Invoice No");
            header.createCell(1).setCellValue("Total");
            var row = s1.createRow(3);
            row.createCell(0).setCellValue("INV-1");
            row.createCell(1).setCellValue(1234.5);
            var formulaRow = s1.createRow(4);
            formulaRow.createCell(0).setCellValue("INV-2");
            formulaRow.createCell(1).setCellFormula("B4*2");                              // formula is evaluated
            wb.createSheet("Empty");
            var s3 = wb.createSheet("Second");
            s3.createRow(0).createCell(0).setCellValue("Invoice No");
            s3.getRow(0).createCell(1).setCellValue("Amount");
            s3.createRow(1).createCell(0).setCellValue("X-1");
            wb.write(out);
        }

        ParsedDocument doc = new SpreadsheetParser().parse(xlsx, FileType.XLSX, ProgressListener.NONE);

        assertThat(doc.tables()).hasSize(2);                       // empty sheet skipped
        ParsedTable register = doc.tables().getFirst();
        assertThat(register.headers()).containsExactly("Invoice No", "Total");
        assertThat(register.rows().get(0).cells()).containsExactly("INV-1", "1234.5");
        assertThat(register.rows().get(1).cells()).containsExactly("INV-2", "2469");
    }

    @Test
    void corruptedExcelFailsPermanently() throws IOException {
        File bad = tmp.resolve("bad.xlsx").toFile();
        Files.write(bad.toPath(), new byte[]{0x50, 0x4B, 0x03, 0x04, 1, 2, 3});
        assertThatThrownBy(() -> new SpreadsheetParser().parse(bad, FileType.XLSX, ProgressListener.NONE))
                .isInstanceOf(ProcessingException.class);
    }

    @Test
    void csvWithSemicolonsAndWindowsEncoding() throws IOException {
        File csv = tmp.resolve("eu.csv").toFile();
        Files.write(csv.toPath(), "Invoice No;Supplier;Total\nA-1;Café Müller;1.234,50\n"
                .getBytes(java.nio.charset.Charset.forName("windows-1252")));

        ParsedDocument doc = new CsvParser().parse(csv, ProgressListener.NONE);

        ParsedTable table = doc.tables().getFirst();
        assertThat(table.headers()).containsExactly("Invoice No", "Supplier", "Total");
        assertThat(table.rows().getFirst().cells()).containsExactly("A-1", "Café Müller", "1.234,50");
    }

    @Test
    void csvWithQuotedCommasAndBom() {
        // \uFEFF becomes the UTF-8 byte-order mark (EF BB BF) that Excel writes at the start of CSV files.
        ParsedTable table = CsvParser.parseText(CsvParser.decode(
                ("\uFEFFInvoice,Description,Amount\nI-1,\"Consulting, March\",500\n").getBytes(StandardCharsets.UTF_8)));
        assertThat(table.headers()).containsExactly("Invoice", "Description", "Amount");
        assertThat(table.rows().getFirst().cells()).containsExactly("I-1", "Consulting, March", "500");
    }

    @Test
    void emptyCsvFails() throws IOException {
        File csv = tmp.resolve("empty.csv").toFile();
        Files.writeString(csv.toPath(), "  \n");
        assertThatThrownBy(() -> new CsvParser().parse(csv, ProgressListener.NONE))
                .isInstanceOf(ProcessingException.class).hasMessageContaining("empty");
    }

    // ------------------------------------------------------------------ type detection & segmentation

    @Test
    void detectsTypeFromContentNotExtension() {
        FileTypeDetector d = new FileTypeDetector();
        assertThat(d.detect("%PDF-1.7".getBytes(), "x.pdf")).contains(FileType.PDF);
        assertThat(d.detect(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47}, "x.png")).contains(FileType.PNG);
        assertThat(d.detect(new byte[]{0x49, 0x49, 0x2A, 0x00}, "scan.tif")).contains(FileType.TIFF);
        assertThat(d.detect("a,b\n1,2".getBytes(), "data.csv")).contains(FileType.CSV);
        assertThat(d.detect("MZ\u0090\u0000".getBytes(StandardCharsets.ISO_8859_1), "invoice.pdf")).isEmpty();
    }

    @Test
    void splitsBatchPdfIntoInvoices() {
        List<ParsedPage> pages = List.of(
                page(1, "ACME\nInvoice No: A-100\nPage 1 of 2"),
                page(2, "more items\nPage 2 of 2"),
                page(3, ""),
                page(4, "Invoice # B-200\nTotal 50"),
                page(5, "continued lines"),
                page(6, "INVOICE NUMBER: C-300"));

        List<InvoiceSegmenter.Segment> segments = new InvoiceSegmenter().segment(pages);

        assertThat(segments).extracting(InvoiceSegmenter.Segment::fromPage).containsExactly(1, 4, 6);
        assertThat(segments).extracting(InvoiceSegmenter.Segment::toPage).containsExactly(2, 5, 6);
    }

    @Test
    void segmentationToleratesOcrNoise() {
        List<ParsedPage> pages = List.of(
                page(1, "Invoice No; A-1\nPage 1 0f 1"),     // ';' and '0f' are typical OCR mistakes
                page(2, "Invoice No: B-2\nPage1/1"));

        assertThat(new InvoiceSegmenter().segment(pages)).hasSize(2);
    }

    @Test
    void pageAfterACompletedInvoiceStartsNewSegment() {
        List<ParsedPage> pages = List.of(
                page(1, "Invoice No: A-1\nPage 1 of 1"),
                page(2, "General terms and conditions ..."),          // no markers at all
                page(3, "Invoice No: B-2\nPage 1 of 1"));

        List<InvoiceSegmenter.Segment> segments = new InvoiceSegmenter().segment(pages);

        assertThat(segments).extracting(InvoiceSegmenter.Segment::fromPage).containsExactly(1, 2, 3);
    }

    // ------------------------------------------------------------------ helpers

    private static ParsedPage page(int n, String text) {
        return new ParsedPage(n, text, PageSource.TEXT_LAYER, null);
    }

    /** Creates a PDF with one page per text; an empty string creates a page without a text layer. */
    private File pdf(String name, String... pageTexts) throws IOException {
        File file = tmp.resolve(name).toFile();
        try (PDDocument doc = new PDDocument()) {
            for (String text : pageTexts) {
                PDPage page = new PDPage();
                doc.addPage(page);
                if (!text.isEmpty()) {
                    try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                        cs.beginText();
                        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                        cs.newLineAtOffset(50, 700);
                        cs.showText(text);
                        cs.endText();
                    }
                }
            }
            doc.save(file);
        }
        return file;
    }
}
