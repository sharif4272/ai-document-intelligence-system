package com.docintel.search;

import com.docintel.api.dto.Dtos.InvoiceSummaryDto;
import com.docintel.api.dto.Dtos.PageHitDto;
import com.docintel.api.dto.Dtos.PageResult;
import com.docintel.common.BadRequestException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * STEP 6 – search over processed invoices and raw document text.
 *
 * <ul>
 *   <li><b>keyword</b>: PostgreSQL full-text search (GIN index) + partial matches on number/supplier,
 *       combined with structured filters (status, supplier, currency, date range, amount range)</li>
 *   <li><b>semantic</b>: the query is embedded and compared with invoice vectors (cosine similarity –
 *       inside PostgreSQL with pgvector, or in Java when pgvector is not installed)</li>
 *   <li><b>hybrid</b>: both result lists merged with Reciprocal Rank Fusion (RRF), robust without tuning</li>
 *   <li><b>pages</b>: full-text search inside the raw text of every page, with highlighted snippets</li>
 * </ul>
 */
@Service
public class SearchService {

    /** Filters for the invoice list / keyword search. Every field is optional. */
    public record InvoiceFilter(String q, String status, String supplier, String currency,
                                LocalDate dateFrom, LocalDate dateTo, BigDecimal minTotal, BigDecimal maxTotal,
                                UUID documentId, int page, int size) {}

    public enum Mode { KEYWORD, SEMANTIC, HYBRID }

    private static final String SELECT = """
            SELECT i.id, i.document_id, d.original_filename, i.invoice_number, i.invoice_date, i.supplier_name,
                   i.customer_name, i.currency, i.subtotal, i.tax, i.total, i.status, i.overall_confidence,
                   i.page_from, i.page_to, i.extraction_source,
                   (SELECT count(*) FROM validation_issues v
                     WHERE v.invoice_id = i.id AND v.severity IN ('ERROR', 'WARNING')) AS issue_count
            """;

    private static final int RRF_K = 60;

    private final NamedParameterJdbcTemplate jdbc;
    private final EmbeddingService embeddings;

    public SearchService(NamedParameterJdbcTemplate jdbc, EmbeddingService embeddings) {
        this.jdbc = jdbc;
        this.embeddings = embeddings;
    }

    // ------------------------------------------------------------------ keyword + filters

    public PageResult<InvoiceSummaryDto> filter(InvoiceFilter f) {
        int size = Math.min(Math.max(1, f.size()), 200);
        int page = Math.max(0, f.page());
        MapSqlParameterSource params = new MapSqlParameterSource();
        String where = buildWhere(f, params);
        boolean hasQuery = f.q() != null && !f.q().isBlank();

        String score = hasQuery ? "ts_rank(i.search_tsv, websearch_to_tsquery('simple', :q))" : "NULL::float8";
        String order = hasQuery ? "score DESC, i.created_at DESC" : "i.created_at DESC, i.sequence_no";
        params.addValue("limit", size).addValue("offset", page * size);

        List<InvoiceSummaryDto> items = jdbc.query(
                SELECT + ", " + score + " AS score FROM invoices i JOIN documents d ON d.id = i.document_id "
                        + where + " ORDER BY " + order + " LIMIT :limit OFFSET :offset",
                params, ROW_MAPPER);
        Long total = jdbc.queryForObject(
                "SELECT count(*) FROM invoices i JOIN documents d ON d.id = i.document_id " + where, params, Long.class);
        return new PageResult<>(items, page, size, total == null ? 0 : total);
    }

    // ------------------------------------------------------------------ semantic / hybrid

    public List<InvoiceSummaryDto> search(String q, Mode mode, int limit) {
        if (q == null || q.isBlank()) {
            throw new BadRequestException("Query 'q' is required");
        }
        int n = Math.min(Math.max(1, limit), 100);
        return switch (mode) {
            case KEYWORD -> filter(new InvoiceFilter(q, null, null, null, null, null, null, null, null, 0, n)).items();
            case SEMANTIC -> semantic(q, n);
            case HYBRID -> hybrid(q, n);
        };
    }

    /**
     * Embeds the query, finds the most similar invoices (pgvector or in-Java cosine, see
     * {@link EmbeddingService}) and loads their summaries in similarity order.
     */
    private List<InvoiceSummaryDto> semantic(String q, int limit) {
        if (!embeddings.isEnabled()) {
            throw new BadRequestException("Semantic search needs an LLM API key (app.llm.api-key)");
        }
        Map<UUID, Double> nearest = embeddings.nearest(embeddings.embedQuery(q), limit);
        if (nearest.isEmpty()) {
            return List.of();
        }
        MapSqlParameterSource params = new MapSqlParameterSource().addValue("ids", nearest.keySet());
        Map<UUID, InvoiceSummaryDto> rows = new HashMap<>();
        jdbc.query(SELECT + ", NULL::float8 AS score FROM invoices i JOIN documents d ON d.id = i.document_id "
                + "WHERE i.id IN (:ids)", params, rs -> {
            InvoiceSummaryDto dto = ROW_MAPPER.mapRow(rs, 0);
            rows.put(dto.id(), dto);
        });
        return nearest.entrySet().stream()
                .filter(e -> rows.containsKey(e.getKey()))
                .map(e -> withScore(rows.get(e.getKey()), e.getValue()))
                .toList();
    }

    /** Reciprocal Rank Fusion: score = Σ 1 / (60 + rank) over both result lists. */
    private List<InvoiceSummaryDto> hybrid(String q, int limit) {
        int candidates = Math.max(limit * 3, 30);
        List<InvoiceSummaryDto> keyword = filter(new InvoiceFilter(q, null, null, null, null, null, null, null, null, 0, candidates)).items();
        List<InvoiceSummaryDto> semantic = embeddings.isEnabled() ? semantic(q, candidates) : List.of();

        Map<UUID, Double> scores = new LinkedHashMap<>();
        Map<UUID, InvoiceSummaryDto> byId = new LinkedHashMap<>();
        addRanks(keyword, scores, byId);
        addRanks(semantic, scores, byId);

        return scores.entrySet().stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                .limit(limit)
                .map(e -> withScore(byId.get(e.getKey()), e.getValue()))
                .toList();
    }

    private static void addRanks(List<InvoiceSummaryDto> list, Map<UUID, Double> scores, Map<UUID, InvoiceSummaryDto> byId) {
        for (int rank = 0; rank < list.size(); rank++) {
            InvoiceSummaryDto dto = list.get(rank);
            scores.merge(dto.id(), 1.0 / (RRF_K + rank + 1), Double::sum);
            byId.putIfAbsent(dto.id(), dto);
        }
    }

    // ------------------------------------------------------------------ raw page text

    public List<PageHitDto> searchPages(String q, int limit) {
        if (q == null || q.isBlank()) {
            throw new BadRequestException("Query 'q' is required");
        }
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("q", q).addValue("limit", Math.min(Math.max(1, limit), 100));
        return jdbc.query("""
                SELECT p.document_id, d.original_filename, p.page_number,
                       ts_headline('simple', p.text, websearch_to_tsquery('simple', :q),
                                   'MaxWords=35, MinWords=12, MaxFragments=2, StartSel=<<, StopSel=>>') AS snippet,
                       ts_rank(p.text_tsv, websearch_to_tsquery('simple', :q)) AS score
                  FROM document_pages p JOIN documents d ON d.id = p.document_id
                 WHERE p.text_tsv @@ websearch_to_tsquery('simple', :q)
                 ORDER BY score DESC, d.created_at DESC
                 LIMIT :limit
                """, params, (rs, i) -> new PageHitDto(rs.getObject("document_id", UUID.class),
                rs.getString("original_filename"), rs.getInt("page_number"), rs.getString("snippet"),
                rs.getDouble("score")));
    }

    // ------------------------------------------------------------------ helpers

    /** Builds the WHERE clause with bind parameters only – user input is never concatenated into SQL. */
    private static String buildWhere(InvoiceFilter f, MapSqlParameterSource params) {
        List<String> conditions = new ArrayList<>();
        if (f.q() != null && !f.q().isBlank()) {
            conditions.add("(i.search_tsv @@ websearch_to_tsquery('simple', :q) OR i.invoice_number ILIKE :qLike "
                    + "OR i.supplier_name ILIKE :qLike OR i.customer_name ILIKE :qLike)");
            params.addValue("q", f.q().strip()).addValue("qLike", like(f.q()));
        }
        if (f.status() != null && !f.status().isBlank()) {
            conditions.add("i.status = :status");
            params.addValue("status", f.status().toUpperCase(Locale.ROOT));
        }
        if (f.supplier() != null && !f.supplier().isBlank()) {
            conditions.add("i.supplier_name ILIKE :supplier");
            params.addValue("supplier", like(f.supplier()));
        }
        if (f.currency() != null && !f.currency().isBlank()) {
            conditions.add("i.currency = :currency");
            params.addValue("currency", f.currency().toUpperCase(Locale.ROOT));
        }
        if (f.dateFrom() != null) {
            conditions.add("i.invoice_date >= :dateFrom");
            params.addValue("dateFrom", Date.valueOf(f.dateFrom()));
        }
        if (f.dateTo() != null) {
            conditions.add("i.invoice_date <= :dateTo");
            params.addValue("dateTo", Date.valueOf(f.dateTo()));
        }
        if (f.minTotal() != null) {
            conditions.add("i.total >= :minTotal");
            params.addValue("minTotal", f.minTotal());
        }
        if (f.maxTotal() != null) {
            conditions.add("i.total <= :maxTotal");
            params.addValue("maxTotal", f.maxTotal());
        }
        if (f.documentId() != null) {
            conditions.add("i.document_id = :documentId");
            params.addValue("documentId", f.documentId());
        }
        return conditions.isEmpty() ? "" : "WHERE " + String.join(" AND ", conditions);
    }

    /** %text% with LIKE wildcards in the user's text escaped. */
    private static String like(String s) {
        return "%" + s.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
    }

    private static InvoiceSummaryDto withScore(InvoiceSummaryDto d, double score) {
        return new InvoiceSummaryDto(d.id(), d.documentId(), d.fileName(), d.invoiceNumber(), d.invoiceDate(),
                d.supplierName(), d.customerName(), d.currency(), d.subtotal(), d.tax(), d.total(), d.status(),
                d.overallConfidence(), d.issueCount(), d.pageFrom(), d.pageTo(), d.extractionSource(),
                Math.round(score * 10000) / 10000.0);
    }

    private static final RowMapper<InvoiceSummaryDto> ROW_MAPPER = (rs, i) -> {
        Date date = rs.getDate("invoice_date");
        double score = rs.getDouble("score");
        Double scoreValue = rs.wasNull() ? null : score;
        double conf = rs.getDouble("overall_confidence");
        Double confValue = rs.wasNull() ? null : conf;
        return new InvoiceSummaryDto(
                rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class),
                rs.getString("original_filename"), rs.getString("invoice_number"),
                date == null ? null : date.toLocalDate(), rs.getString("supplier_name"),
                rs.getString("customer_name"), rs.getString("currency"),
                rs.getBigDecimal("subtotal"), rs.getBigDecimal("tax"), rs.getBigDecimal("total"),
                rs.getString("status"), confValue, rs.getInt("issue_count"),
                (Integer) rs.getObject("page_from"), (Integer) rs.getObject("page_to"),
                rs.getString("extraction_source"), scoreValue);
    };
}
