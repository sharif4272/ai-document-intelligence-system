package com.docintel.api;

import com.docintel.api.dto.Dtos.RetryResultDto;
import com.docintel.api.dto.Dtos.StatsDto;
import com.docintel.document.DocumentService;
import com.docintel.jobs.StatsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Dashboard numbers and failed-job reprocessing. */
@RestController
@RequestMapping("/api")
@Tag(name = "System")
public class SystemController {

    private final DocumentService documents;
    private final StatsService stats;

    public SystemController(DocumentService documents, StatsService stats) {
        this.documents = documents;
        this.stats = stats;
    }

    @Operation(summary = "Re-queue every document whose processing failed")
    @PostMapping("/jobs/retry-failed")
    public RetryResultDto retryFailed() {
        return new RetryResultDto(documents.retryFailed());
    }

    @Operation(summary = "Counts for the dashboard")
    @GetMapping("/stats")
    public StatsDto stats() {
        return stats.stats();
    }
}
