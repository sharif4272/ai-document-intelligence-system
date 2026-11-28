package com.docintel.api;

import com.docintel.api.dto.Dtos.ApproveRequest;
import com.docintel.api.dto.Dtos.CorrectionRequest;
import com.docintel.api.dto.Dtos.InvoiceDetailDto;
import com.docintel.api.dto.Dtos.InvoiceSummaryDto;
import com.docintel.api.dto.Dtos.PageResult;
import com.docintel.invoice.InvoiceService;
import com.docintel.search.SearchService;
import com.docintel.search.SearchService.InvoiceFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Browse, filter, review, correct and approve extracted invoices. */
@RestController
@RequestMapping("/api/invoices")
@Tag(name = "Invoices")
public class InvoiceController {

    private final InvoiceService invoices;
    private final SearchService search;

    public InvoiceController(InvoiceService invoices, SearchService search) {
        this.invoices = invoices;
        this.search = search;
    }

    @Operation(summary = "List / filter invoices. q = keyword search; status=NEEDS_REVIEW gives the review queue.")
    @GetMapping
    public PageResult<InvoiceSummaryDto> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String supplier,
            @RequestParam(required = false) String currency,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateFrom,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) BigDecimal minTotal,
            @RequestParam(required = false) BigDecimal maxTotal,
            @RequestParam(required = false) UUID documentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return search.filter(new InvoiceFilter(q, status, supplier, currency, dateFrom, dateTo,
                minTotal, maxTotal, documentId, page, size));
    }

    @Operation(summary = "Full invoice: fields, confidence, evidence, line items, validation issues, correction history")
    @GetMapping("/{id}")
    public InvoiceDetailDto get(@PathVariable UUID id) {
        return invoices.getDetail(id);
    }

    @Operation(summary = "Correct extracted values (audited). The invoice is re-validated afterwards.")
    @PatchMapping("/{id}")
    public InvoiceDetailDto correct(@PathVariable UUID id, @Valid @RequestBody CorrectionRequest request) {
        InvoiceDetailDto result = invoices.correct(id, request);
        invoices.reindex(id);
        return result;
    }

    @Operation(summary = "Mark the invoice as reviewed and approved")
    @PostMapping("/{id}/approve")
    public InvoiceDetailDto approve(@PathVariable UUID id, @RequestBody(required = false) ApproveRequest request) {
        return invoices.approve(id, request == null ? null : request.reviewedBy());
    }
}
