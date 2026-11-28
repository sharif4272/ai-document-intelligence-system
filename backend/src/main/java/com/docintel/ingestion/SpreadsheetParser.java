package com.docintel.ingestion;

import com.docintel.common.ProcessingException;
import com.docintel.document.FileType;
import com.docintel.document.PageSource;
import com.docintel.ingestion.ParsedTable.TableRow;
import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellValue;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

import java.io.File;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads .xlsx and .xls workbooks with Apache POI. Every non-empty sheet becomes one table and one "page".
 *
 * <p>Cell handling:
 * <ul>
 *   <li>date cells → ISO date (2024-03-15), so no US/EU ambiguity</li>
 *   <li>numbers → plain decimal string without exponent (1234.5, not 1.2345E3)</li>
 *   <li>formulas → evaluated; if evaluation fails the cached result is used</li>
 * </ul>
 */
@Component
public class SpreadsheetParser {

    /** Guards against gigantic sheets; larger files should be split or streamed. */
    private static final int MAX_ROWS_PER_SHEET = 200_000;
    private static final int TEXT_PREVIEW_ROWS = 500;

    public ParsedDocument parse(File file, FileType type, ProgressListener progress) {
        List<ParsedTable> tables = new ArrayList<>();
        List<ParsedPage> pages = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // readOnly = true: we never modify the user's workbook.
        try (Workbook workbook = WorkbookFactory.create(file, null, true)) {
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            DataFormatter formatter = new DataFormatter(Locale.US);
            int sheetCount = workbook.getNumberOfSheets();

            for (int s = 0; s < sheetCount; s++) {
                Sheet sheet = workbook.getSheetAt(s);
                List<TableRow> rawRows = readRows(sheet, evaluator, formatter, warnings);
                ParsedTable table = TableBuilder.build(sheet.getSheetName(), rawRows);
                if (!table.headers().isEmpty()) {
                    tables.add(table);
                    pages.add(new ParsedPage(pages.size() + 1, table.toText(TEXT_PREVIEW_ROWS),
                            PageSource.SPREADSHEET, null));
                }
                progress.onProgress(s + 1, sheetCount);
            }
        } catch (EncryptedDocumentException e) {
            throw ProcessingException.permanent("Workbook is password-protected", e);
        } catch (ProcessingException e) {
            throw e;
        } catch (Exception e) {
            // IOException, NotOfficeXmlFileException, OLE2 corruption, ...
            throw ProcessingException.permanent("Spreadsheet is corrupted or unreadable: " + e.getMessage(), e);
        }

        if (tables.isEmpty()) {
            throw ProcessingException.permanent("Spreadsheet contains no data");
        }
        return new ParsedDocument(type, pages, tables, warnings);
    }

    private static List<TableRow> readRows(Sheet sheet, FormulaEvaluator evaluator, DataFormatter formatter,
                                           List<String> warnings) {
        List<TableRow> rows = new ArrayList<>();
        for (Row row : sheet) {
            if (rows.size() >= MAX_ROWS_PER_SHEET) {
                warnings.add("Sheet '" + sheet.getSheetName() + "' truncated at " + MAX_ROWS_PER_SHEET + " rows");
                break;
            }
            short lastCell = row.getLastCellNum();
            if (lastCell <= 0) {
                continue;
            }
            List<String> cells = new ArrayList<>(lastCell);
            for (int c = 0; c < lastCell; c++) {
                cells.add(cellToString(row.getCell(c), evaluator, formatter));
            }
            rows.add(new TableRow(row.getRowNum() + 1, cells));
        }
        return rows;
    }

    static String cellToString(Cell cell, FormulaEvaluator evaluator, DataFormatter formatter) {
        if (cell == null) {
            return "";
        }
        try {
            return switch (cell.getCellType()) {
                case STRING -> cell.getStringCellValue().strip();
                case NUMERIC -> DateUtil.isCellDateFormatted(cell)
                        ? cell.getLocalDateTimeCellValue().toLocalDate().toString()
                        : plainNumber(cell.getNumericCellValue());
                case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
                case FORMULA -> formulaToString(cell, evaluator, formatter);
                default -> "";
            };
        } catch (Exception e) {
            return formatter.formatCellValue(cell).strip();
        }
    }

    private static String formulaToString(Cell cell, FormulaEvaluator evaluator, DataFormatter formatter) {
        try {
            CellValue value = evaluator.evaluate(cell);
            return switch (value.getCellType()) {
                case NUMERIC -> DateUtil.isCellDateFormatted(cell)
                        ? DateUtil.getLocalDateTime(value.getNumberValue()).toLocalDate().toString()
                        : plainNumber(value.getNumberValue());
                case STRING -> value.getStringValue().strip();
                case BOOLEAN -> String.valueOf(value.getBooleanValue());
                default -> "";
            };
        } catch (Exception e) {
            // e.g. references to external workbooks: fall back to the value Excel cached when saving
            return formatter.formatCellValue(cell).strip();
        }
    }

    private static String plainNumber(double value) {
        return BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
    }
}
