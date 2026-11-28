package com.docintel.jobs;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Durable background job queue stored in PostgreSQL (table {@code processing_jobs}) – no Redis needed.
 *
 * <p>How workers avoid taking the same job twice: {@code SELECT ... FOR UPDATE SKIP LOCKED} locks the
 * chosen row and makes every other worker skip it. This is safe even with several application
 * instances, and jobs survive restarts because they live in the database.
 *
 * <pre>
 *   QUEUED ──claim──► RUNNING ──► SUCCEEDED
 *     ▲                 │
 *     └── retry later ◄─┤ (temporary error, attempts left; run_after = now + backoff)
 *                       └──► FAILED (permanent error or no attempts left)
 * </pre>
 */
@Repository
public class JobQueue {

    /** A job that this worker now owns. */
    public record ClaimedJob(UUID id, UUID documentId, int attempts, int maxAttempts) {}

    private final JdbcTemplate jdbc;

    public JobQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UUID enqueue(UUID documentId, int maxAttempts) {
        return jdbc.queryForObject("""
                INSERT INTO processing_jobs (document_id, status, max_attempts)
                VALUES (?, 'QUEUED', ?)
                RETURNING id
                """, UUID.class, documentId, maxAttempts);
    }

    /** Atomically takes the oldest runnable job, or returns empty when there is nothing to do. */
    public Optional<ClaimedJob> claim(String workerId) {
        List<ClaimedJob> rows = jdbc.query("""
                UPDATE processing_jobs
                   SET status = 'RUNNING', attempts = attempts + 1,
                       locked_by = ?, locked_at = now(), updated_at = now()
                 WHERE id = (SELECT id FROM processing_jobs
                              WHERE status = 'QUEUED' AND run_after <= now()
                              ORDER BY run_after, created_at
                              FOR UPDATE SKIP LOCKED
                              LIMIT 1)
                RETURNING id, document_id, attempts, max_attempts
                """,
                (rs, i) -> new ClaimedJob(rs.getObject("id", UUID.class), rs.getObject("document_id", UUID.class),
                        rs.getInt("attempts"), rs.getInt("max_attempts")),
                workerId);
        return rows.stream().findFirst();
    }

    public void succeed(UUID jobId) {
        jdbc.update("""
                UPDATE processing_jobs
                   SET status = 'SUCCEEDED', finished_at = now(), updated_at = now(), locked_by = NULL, last_error = NULL
                 WHERE id = ?
                """, jobId);
    }

    /** Puts the job back in the queue; it becomes runnable again after {@code delay}. */
    public void retryLater(UUID jobId, String error, Duration delay) {
        jdbc.update("""
                UPDATE processing_jobs
                   SET status = 'QUEUED', last_error = ?, locked_by = NULL, locked_at = NULL, updated_at = now(),
                       run_after = now() + (? * interval '1 millisecond')
                 WHERE id = ?
                """, truncate(error), delay.toMillis(), jobId);
    }

    public void fail(UUID jobId, String error) {
        jdbc.update("""
                UPDATE processing_jobs
                   SET status = 'FAILED', last_error = ?, finished_at = now(), updated_at = now(), locked_by = NULL
                 WHERE id = ?
                """, truncate(error), jobId);
    }

    /**
     * Crash recovery: a job that has been RUNNING for too long belongs to a worker that died
     * (e.g. the application was stopped). Put it back in the queue.
     *
     * @return ids of the affected documents
     */
    public List<UUID> requeueStale(Duration staleAfter) {
        return jdbc.queryForList("""
                UPDATE processing_jobs
                   SET status = 'QUEUED', locked_by = NULL, locked_at = NULL, updated_at = now(),
                       last_error = 'Recovered after worker timeout'
                 WHERE status = 'RUNNING' AND locked_at < now() - (? * interval '1 millisecond')
                RETURNING document_id
                """, UUID.class, staleAfter.toMillis());
    }

    /** Puts every RUNNING job back in the queue (used once at start-up, see {@link JobWorker}). */
    public List<UUID> requeueAllRunning() {
        return jdbc.queryForList("""
                UPDATE processing_jobs
                   SET status = 'QUEUED', locked_by = NULL, locked_at = NULL, updated_at = now(), run_after = now(),
                       last_error = 'Interrupted by application restart'
                 WHERE status = 'RUNNING'
                RETURNING document_id
                """, UUID.class);
    }

    public boolean hasActiveJob(UUID documentId) {
        Boolean active = jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM processing_jobs
                                WHERE document_id = ? AND status IN ('QUEUED', 'RUNNING'))
                """, Boolean.class, documentId);
        return Boolean.TRUE.equals(active);
    }

    public long countByStatus(String status) {
        Long n = jdbc.queryForObject("SELECT count(*) FROM processing_jobs WHERE status = ?", Long.class, status);
        return n == null ? 0 : n;
    }

    private static String truncate(String s) {
        if (s == null) {
            return null;
        }
        return s.length() > 2000 ? s.substring(0, 2000) : s;
    }
}
