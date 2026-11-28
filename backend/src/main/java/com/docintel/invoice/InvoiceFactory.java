package com.docintel.invoice;

import com.docintel.common.TextNormalizer;
import com.docintel.extraction.ExtractedInvoice;
import com.docintel.extraction.ExtractionPrompts;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Converts an {@link ExtractedInvoice} (extraction result) into an {@link Invoice} entity ready to be stored. */
public final class InvoiceFactory {

    private InvoiceFactory() {
    }

    public static Invoice create(UUID documentId, int sequenceNo, ExtractedInvoice x) {
        Invoice inv = new Invoice();
        inv.setDocumentId(documentId);
        inv.setSequenceNo(sequenceNo);
        inv.setPageFrom(x.pageFrom());
        inv.setPageTo(x.pageTo());
        inv.setExtractionSource(x.source());
        inv.setStatus(InvoiceStatus.NEEDS_REVIEW); // final status is set by validation

        inv.setInvoiceNumber(x.invoiceNumber());
        inv.setInvoiceNumberNorm(TextNormalizer.invoiceNumber(x.invoiceNumber()));
        inv.setInvoiceDate(x.invoiceDate());
        inv.setSupplierName(x.supplierName());
        inv.setSupplierNorm(TextNormalizer.company(x.supplierName()));
        inv.setCustomerName(x.customerName());
        inv.setCurrency(x.currency());
        inv.setSubtotal(x.subtotal());
        inv.setTax(x.tax());
        inv.setTotal(x.total());
        inv.setSourceText(x.sourceText());
        inv.setOverallConfidence(round(x.overallConfidence()));
        inv.setFieldConfidence(new HashMap<>(x.fieldConfidence()));

        // Everything needed for review and audit is kept in the JSONB "extraction" column.
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("source", x.source().name());
        if (x.source() == ExtractionSource.LLM) {
            meta.put("prompt_version", ExtractionPrompts.VERSION);
        }
        meta.put("evidence", x.evidence());
        meta.put("ungrounded_fields", new ArrayList<>(x.ungroundedFields()));
        meta.put("suggestions", x.suggestions());
        meta.put("parse_problems", new ArrayList<>(x.parseProblems()));
        if (x.notes() != null) {
            meta.put("notes", x.notes());
        }
        inv.setExtraction(meta);

        List<LineItem> items = new ArrayList<>();
        int lineNo = 1;
        for (ExtractedInvoice.ExtractedLineItem li : x.lineItems()) {
            items.add(new LineItem(lineNo++, li.description(), li.quantity(), li.unitPrice(), li.amount()));
        }
        inv.replaceLineItems(items);
        return inv;
    }

    private static double round(double v) {
        return Math.round(v * 1000) / 1000.0;
    }
}
