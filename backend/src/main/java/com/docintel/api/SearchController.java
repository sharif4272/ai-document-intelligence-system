package com.docintel.api;

import com.docintel.api.dto.Dtos.InvoiceSummaryDto;
import com.docintel.api.dto.Dtos.PageHitDto;
import com.docintel.common.BadRequestException;
import com.docintel.search.SearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;

/** Keyword, semantic and hybrid search over processed documents. */
@RestController
@RequestMapping("/api/search")
@Tag(name = "Search")
public class SearchController {

    private final SearchService search;

    public SearchController(SearchService search) {
        this.search = search;
    }

    @Operation(summary = "Search invoices. mode = keyword | semantic | hybrid (default)")
    @GetMapping
    public List<InvoiceSummaryDto> search(@RequestParam String q,
                                          @RequestParam(defaultValue = "hybrid") String mode,
                                          @RequestParam(defaultValue = "20") int limit) {
        SearchService.Mode m;
        try {
            m = SearchService.Mode.valueOf(mode.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("mode must be keyword, semantic or hybrid");
        }
        return search.search(q, m, limit);
    }

    @Operation(summary = "Full-text search inside the raw text of all pages, with highlighted snippets")
    @GetMapping("/pages")
    public List<PageHitDto> pages(@RequestParam String q, @RequestParam(defaultValue = "20") int limit) {
        return search.searchPages(q, limit);
    }
}
