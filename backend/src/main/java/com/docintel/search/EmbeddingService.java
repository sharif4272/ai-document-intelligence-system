package com.docintel.search;

import com.docintel.extraction.LlmClient;
import com.docintel.invoice.Invoice;
import com.docintel.invoice.LineItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Array;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Creates semantic-search vectors for invoices, stores them, and finds the nearest ones for a query.
 *
 * <p>The embedded text is a compact description ("Invoice INV-7 from Acme Ltd to Globex, 2024-03-01,
 * total 1,250.00 USD. Items: cloud hosting, support ...") so that natural-language queries such as
 * "hosting invoices from Acme" find the right records even without exact keywords.
 *
 * <p>Two storage modes, chosen automatically from the database schema (see migration V1, section 6):
 * <ul>
 *   <li><b>PGVECTOR</b> – column type {@code vector(1536)} with an HNSW index; similarity search runs
 *       inside PostgreSQL. Used whenever the pgvector extension is installed.</li>
 *   <li><b>ARRAY</b> – column type {@code real[]}; cosine similarity is computed in Java over all
 *       vectors. Portable (no native extension) and fast enough for tens of thousands of invoices.</li>
 * </ul>
 */
@Service
public class EmbeddingService {

    public enum Mode { PGVECTOR, ARRAY }

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final LlmClient llm;
    private final JdbcTemplate jdbc;
    private volatile Mode mode; // detected lazily on first use

    public EmbeddingService(LlmClient llm, JdbcTemplate jdbc) {
        this.llm = llm;
        this.jdbc = jdbc;
    }

    public boolean isEnabled() {
        return llm.isConfigured();
    }

    /** PGVECTOR when the embedding column has the pgvector type, otherwise ARRAY. */
    public Mode mode() {
        if (mode == null) {
            List<String> types = jdbc.queryForList("""
                    SELECT udt_name FROM information_schema.columns
                     WHERE table_name = 'invoices' AND column_name = 'embedding'
                    """, String.class);
            mode = !types.isEmpty() && "vector".equals(types.getFirst()) ? Mode.PGVECTOR : Mode.ARRAY;
            log.info("Semantic search mode: {}", mode);
        }
        return mode;
    }

    public void index(Invoice invoice) {
        if (!isEnabled() || invoice.getId() == null) {
            return;
        }
        float[] vector = llm.embed(describe(invoice));
        store(invoice.getId(), vector);
    }

    public float[] embedQuery(String query) {
        return llm.embed(query);
    }

    void store(UUID invoiceId, float[] vector) {
        if (mode() == Mode.PGVECTOR) {
            jdbc.update("UPDATE invoices SET embedding = CAST(? AS vector) WHERE id = ?", toLiteral(vector, '[', ']'), invoiceId);
        } else {
            jdbc.update("UPDATE invoices SET embedding = CAST(? AS real[]) WHERE id = ?", toLiteral(vector, '{', '}'), invoiceId);
        }
    }

    /**
     * Returns up to {@code limit} invoice ids most similar to the query vector, best first,
     * with cosine similarity (1 = identical meaning, 0 = unrelated).
     */
    public Map<UUID, Double> nearest(float[] query, int limit) {
        return mode() == Mode.PGVECTOR ? nearestPgvector(query, limit) : nearestInJava(query, limit);
    }

    private Map<UUID, Double> nearestPgvector(float[] query, int limit) {
        Map<UUID, Double> result = new LinkedHashMap<>();
        String vec = toLiteral(query, '[', ']');
        jdbc.query("""
                SELECT id, 1 - (embedding <=> CAST(? AS vector)) AS score
                  FROM invoices
                 WHERE embedding IS NOT NULL
                 ORDER BY embedding <=> CAST(? AS vector)
                 LIMIT ?
                """, rs -> {
            result.put(rs.getObject("id", UUID.class), rs.getDouble("score"));
        }, vec, vec, limit);
        return result;
    }

    /** Brute-force cosine similarity with a bounded min-heap that keeps only the best {@code limit} hits. */
    private Map<UUID, Double> nearestInJava(float[] query, int limit) {
        double queryNorm = norm(query);
        PriorityQueue<Map.Entry<UUID, Double>> best = new PriorityQueue<>(Comparator.comparingDouble(Map.Entry::getValue));
        jdbc.query("SELECT id, embedding FROM invoices WHERE embedding IS NOT NULL", rs -> {
            Array array = rs.getArray("embedding");
            Object[] values = (Object[]) array.getArray();
            double score = cosine(query, queryNorm, values);
            best.offer(Map.entry(rs.getObject("id", UUID.class), score));
            if (best.size() > limit) {
                best.poll(); // drop the weakest
            }
        });
        return best.stream()
                .sorted(Map.Entry.<UUID, Double>comparingByValue().reversed())
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, LinkedHashMap::new));
    }

    static double cosine(float[] query, double queryNorm, Object[] other) {
        if (other.length != query.length || queryNorm == 0) {
            return 0;
        }
        double dot = 0;
        double otherNorm = 0;
        for (int i = 0; i < query.length; i++) {
            double v = ((Number) other[i]).doubleValue();
            dot += query[i] * v;
            otherNorm += v * v;
        }
        return otherNorm == 0 ? 0 : dot / (queryNorm * Math.sqrt(otherNorm));
    }

    private static double norm(float[] v) {
        double sum = 0;
        for (float x : v) {
            sum += x * x;
        }
        return Math.sqrt(sum);
    }

    /** "[0.1,0.2]" for pgvector, "{0.1,0.2}" for a PostgreSQL array. */
    static String toLiteral(float[] vector, char open, char close) {
        StringBuilder sb = new StringBuilder(vector.length * 10).append(open);
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        return sb.append(close).toString();
    }

    static String describe(Invoice inv) {
        StringBuilder sb = new StringBuilder("Invoice");
        if (inv.getInvoiceNumber() != null) sb.append(' ').append(inv.getInvoiceNumber());
        if (inv.getSupplierName() != null) sb.append(" from ").append(inv.getSupplierName());
        if (inv.getCustomerName() != null) sb.append(" to ").append(inv.getCustomerName());
        if (inv.getInvoiceDate() != null) sb.append(", dated ").append(inv.getInvoiceDate());
        if (inv.getTotal() != null) {
            sb.append(", total ").append(inv.getTotal().toPlainString());
            if (inv.getCurrency() != null) sb.append(' ').append(inv.getCurrency());
        }
        sb.append('.');
        String items = inv.getLineItems().stream()
                .map(LineItem::getDescription)
                .filter(d -> d != null && !d.isBlank())
                .limit(30)
                .collect(Collectors.joining("; "));
        if (!items.isEmpty()) {
            sb.append(" Items: ").append(items).append('.');
        }
        return sb.toString();
    }
}
