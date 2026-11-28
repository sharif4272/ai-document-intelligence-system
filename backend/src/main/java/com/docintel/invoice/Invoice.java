package com.docintel.invoice;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * One extracted invoice (table {@code invoices}).
 *
 * <p>Note: the {@code embedding} (pgvector) and {@code search_tsv} (full-text) columns are
 * intentionally NOT mapped here. They are written/read with plain SQL in the search package,
 * which keeps the entity simple and avoids custom Hibernate types.
 */
@Entity
@Table(name = "invoices")
public class Invoice {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false)
    private UUID documentId;

    private int sequenceNo;
    private Integer pageFrom;
    private Integer pageTo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private ExtractionSource extractionSource;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private InvoiceStatus status;

    // ----- extracted business fields (null = not found, never invented) -----
    private String invoiceNumber;
    private String invoiceNumberNorm;
    private LocalDate invoiceDate;
    private String supplierName;
    private String supplierNorm;
    private String customerName;
    private String currency;
    private BigDecimal subtotal;
    private BigDecimal tax;
    private BigDecimal total;

    // ----- AI metadata -----
    private Double overallConfidence;

    /** Per-field confidence 0..1, e.g. {"total": 0.97}. Stored as JSONB. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> fieldConfidence;

    /** Raw structured model output including evidence snippets. Stored as JSONB. */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private Map<String, Object> extraction;

    @Column(columnDefinition = "text")
    private String sourceText;

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("lineNo ASC")
    private List<LineItem> lineItems = new ArrayList<>();

    @OneToMany(mappedBy = "invoice", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<ValidationIssue> issues = new ArrayList<>();

    private Instant createdAt;
    private Instant updatedAt;
    private Instant reviewedAt;

    @PrePersist
    void onCreate() {
        createdAt = updatedAt = Instant.now();
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    // ----- helpers that keep both sides of the relationship in sync -----

    public void replaceLineItems(List<LineItem> items) {
        lineItems.clear();
        for (LineItem item : items) {
            item.setInvoice(this);
            lineItems.add(item);
        }
    }

    public void replaceIssues(List<ValidationIssue> newIssues) {
        issues.clear();
        for (ValidationIssue issue : newIssues) {
            issue.setInvoice(this);
            issues.add(issue);
        }
    }

    // ----- getters / setters -----

    public UUID getId() { return id; }
    public UUID getDocumentId() { return documentId; }
    public void setDocumentId(UUID v) { this.documentId = v; }
    public int getSequenceNo() { return sequenceNo; }
    public void setSequenceNo(int v) { this.sequenceNo = v; }
    public Integer getPageFrom() { return pageFrom; }
    public void setPageFrom(Integer v) { this.pageFrom = v; }
    public Integer getPageTo() { return pageTo; }
    public void setPageTo(Integer v) { this.pageTo = v; }
    public ExtractionSource getExtractionSource() { return extractionSource; }
    public void setExtractionSource(ExtractionSource v) { this.extractionSource = v; }
    public InvoiceStatus getStatus() { return status; }
    public void setStatus(InvoiceStatus v) { this.status = v; }
    public String getInvoiceNumber() { return invoiceNumber; }
    public void setInvoiceNumber(String v) { this.invoiceNumber = v; }
    public String getInvoiceNumberNorm() { return invoiceNumberNorm; }
    public void setInvoiceNumberNorm(String v) { this.invoiceNumberNorm = v; }
    public LocalDate getInvoiceDate() { return invoiceDate; }
    public void setInvoiceDate(LocalDate v) { this.invoiceDate = v; }
    public String getSupplierName() { return supplierName; }
    public void setSupplierName(String v) { this.supplierName = v; }
    public String getSupplierNorm() { return supplierNorm; }
    public void setSupplierNorm(String v) { this.supplierNorm = v; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String v) { this.customerName = v; }
    public String getCurrency() { return currency; }
    public void setCurrency(String v) { this.currency = v; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal v) { this.subtotal = v; }
    public BigDecimal getTax() { return tax; }
    public void setTax(BigDecimal v) { this.tax = v; }
    public BigDecimal getTotal() { return total; }
    public void setTotal(BigDecimal v) { this.total = v; }
    public Double getOverallConfidence() { return overallConfidence; }
    public void setOverallConfidence(Double v) { this.overallConfidence = v; }
    public Map<String, Object> getFieldConfidence() { return fieldConfidence; }
    public void setFieldConfidence(Map<String, Object> v) { this.fieldConfidence = v; }
    public Map<String, Object> getExtraction() { return extraction; }
    public void setExtraction(Map<String, Object> v) { this.extraction = v; }
    public String getSourceText() { return sourceText; }
    public void setSourceText(String v) { this.sourceText = v; }
    public List<LineItem> getLineItems() { return lineItems; }
    public List<ValidationIssue> getIssues() { return issues; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public void setReviewedAt(Instant v) { this.reviewedAt = v; }
}
