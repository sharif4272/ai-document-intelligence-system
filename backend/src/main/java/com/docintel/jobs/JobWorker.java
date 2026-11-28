package com.docintel.jobs;

import com.docintel.common.ProcessingException;
import com.docintel.config.AppProperties;
import com.docintel.jobs.JobQueue.ClaimedJob;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;

/**
 * Background worker: polls the job queue and runs {@link DocumentPipeline} for each claimed job.
 *
 * <ul>
 *   <li>At most {@code app.jobs.worker-concurrency} documents are processed at the same time.</li>
 *   <li>Temporary failures (LLM rate limit, network) are retried with exponential backoff.</li>
 *   <li>Permanent failures (corrupted file) fail immediately with a readable error message.</li>
 *   <li>Jobs orphaned by a crash/restart are recovered automatically.</li>
 * </ul>
 */
@Component
public class JobWorker {

    private static final Logger log = LoggerFactory.getLogger(JobWorker.class);

    private final JobQueue queue;
    private final DocumentPipeline pipeline;
    private final DocumentStateService state;
    private final AppProperties.Jobs config;
    private final String workerId = "worker-" + UUID.randomUUID().toString().substring(0, 8);
    private final Semaphore slots;
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    public JobWorker(JobQueue queue, DocumentPipeline pipeline, DocumentStateService state, AppProperties props) {
        this.queue = queue;
        this.pipeline = pipeline;
        this.state = state;
        this.config = props.jobs();
        this.slots = new Semaphore(config.workerConcurrency());
    }

    /** Claims as many jobs as there are free slots. */
    @Scheduled(fixedDelayString = "${app.jobs.poll-interval}", initialDelayString = "PT3S")
    public void poll() {
        while (slots.tryAcquire()) {
            ClaimedJob job;
            try {
                job = queue.claim(workerId).orElse(null);
            } catch (RuntimeException e) {
                slots.release();
                log.error("Could not poll job queue", e);
                return;
            }
            if (job == null) {
                slots.release();
                return;
            }
            executor.submit(() -> {
                try {
                    run(job);
                } finally {
                    slots.release();
                }
            });
        }
    }

    void run(ClaimedJob job) {
        log.info("Processing document {} (job {}, attempt {}/{})", job.documentId(), job.id(), job.attempts(), job.maxAttempts());
        try {
            pipeline.process(job.documentId(), job.attempts());
            queue.succeed(job.id());
        } catch (ProcessingException e) {
            handleFailure(job, e.getMessage(), e.isRetryable(), e);
        } catch (Exception e) {
            // Unknown errors (e.g. database hiccup) are treated as temporary.
            handleFailure(job, "Unexpected error: " + e.getMessage(), true, e);
        } catch (Throwable t) {
            // JVM errors (e.g. a native OCR library that cannot be loaded) must not leave the job stuck in RUNNING.
            handleFailure(job, "Fatal error: " + t, false, t);
        }
    }

    private void handleFailure(ClaimedJob job, String message, boolean retryable, Throwable e) {
        boolean willRetry = retryable && job.attempts() < job.maxAttempts();
        try {
            if (willRetry) {
                Duration delay = config.baseBackoff().multipliedBy(1L << (job.attempts() - 1)); // 10s, 20s, 40s ...
                log.warn("Document {} failed (attempt {}), retrying in {}: {}", job.documentId(), job.attempts(), delay, message);
                queue.retryLater(job.id(), message, delay);
                state.markRetrying(job.documentId(), message, job.attempts(), delay.toMillis());
            } else if (e instanceof ProcessingException) {
                // Expected, explained failure (corrupted file, password, empty sheet ...): no stack trace needed.
                log.warn("Document {} failed permanently: {}", job.documentId(), message);
                queue.fail(job.id(), message);
                state.markFailed(job.documentId(), message);
            } else {
                log.error("Document {} failed permanently: {}", job.documentId(), message, e);
                queue.fail(job.id(), message);
                state.markFailed(job.documentId(), message);
            }
        } catch (RuntimeException inner) {
            log.error("Could not record failure of job {}", job.id(), inner);
        }
    }

    /**
     * After a restart, jobs that were RUNNING belong to the previous (dead) process. With a single
     * instance they can be re-queued immediately instead of waiting for the stale timeout.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void recoverInterruptedJobs() {
        if (!config.recoverOnStartup()) {
            return;
        }
        for (UUID documentId : queue.requeueAllRunning()) {
            log.warn("Re-queued document {} interrupted by restart", documentId);
            state.log(documentId, "RECOVERY", "WARN", "Processing was interrupted by a restart; job re-queued", null);
        }
    }

    /** Crash recovery, once a minute. */
    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT10S")
    public void recoverStaleJobs() {
        List<UUID> recovered = queue.requeueStale(config.staleAfter());
        for (UUID documentId : recovered) {
            log.warn("Recovered stale job for document {}", documentId);
            state.log(documentId, "RECOVERY", "WARN", "Worker timed out; job was re-queued", null);
        }
    }

    @PreDestroy
    void shutdown() {
        executor.shutdown();
    }
}
