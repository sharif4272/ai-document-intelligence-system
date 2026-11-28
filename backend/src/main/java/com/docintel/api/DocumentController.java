package com.docintel.api;

import com.docintel.api.dto.Dtos.DocumentDto;
import com.docintel.api.dto.Dtos.DocumentStatusDto;
import com.docintel.api.dto.Dtos.InvoiceSummaryDto;
import com.docintel.api.dto.Dtos.PageDto;
import com.docintel.api.dto.Dtos.PageResult;
import com.docintel.api.dto.Dtos.ProcessingEventDto;
import com.docintel.document.Document;
import com.docintel.document.DocumentPageRepository;
import com.docintel.document.DocumentService;
import com.docintel.document.DocumentService.UploadOutcome;
import com.docintel.document.DocumentStatus;
import com.docintel.jobs.ProcessingEventRepository;
import com.docintel.search.SearchService;
import com.docintel.search.SearchService.InvoiceFilter;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/** Upload documents, follow their processing and read the results. */
@RestController
@RequestMapping("/api/documents")
@Tag(name = "Documents")
public class DocumentController {

    private final DocumentService documents;
    private final DocumentPageRepository pages;
    private final ProcessingEventRepository events;
    private final SearchService search;

    public DocumentController(DocumentService documents, DocumentPageRepository pages,
                              ProcessingEventRepository events, SearchService search) {
        this.documents = documents;
        this.pages = pages;
        this.events = events;
        this.search = search;
    }

    @Operation(summary = "Upload one or more files (PDF, JPG, PNG, TIFF, XLSX, XLS, CSV). Processing runs in the background.")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public List<UploadOutcome> upload(@RequestPart("files") List<MultipartFile> files) {
        return documents.upload(files);
    }

    @Operation(summary = "List documents, newest first")
    @GetMapping
    public PageResult<DocumentDto> list(@RequestParam(required = false) DocumentStatus status,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "20") int size) {
        Page<Document> result = documents.list(status, page, size);
        return new PageResult<>(result.map(DocumentDto::from).getContent(), result.getNumber(), result.getSize(),
                result.getTotalElements());
    }

    @GetMapping("/{id}")
    public DocumentDto get(@PathVariable UUID id) {
        return DocumentDto.from(documents.get(id));
    }

    @Operation(summary = "Lightweight processing status for polling (status, stage, progress %)")
    @GetMapping("/{id}/status")
    public DocumentStatusDto status(@PathVariable UUID id) {
        return DocumentStatusDto.from(documents.get(id));
    }

    @Operation(summary = "Processing history / timeline")
    @GetMapping("/{id}/events")
    public List<ProcessingEventDto> events(@PathVariable UUID id) {
        documents.get(id);
        return events.findByDocumentIdOrderByCreatedAtAscIdAsc(id).stream().map(ProcessingEventDto::from).toList();
    }

    @Operation(summary = "Extracted raw text per page")
    @GetMapping("/{id}/pages")
    public List<PageDto> pages(@PathVariable UUID id) {
        documents.get(id);
        return pages.findByDocumentIdOrderByPageNumberAsc(id).stream().map(PageDto::from).toList();
    }

    @Operation(summary = "Invoices extracted from this document")
    @GetMapping("/{id}/invoices")
    public PageResult<InvoiceSummaryDto> invoices(@PathVariable UUID id,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "100") int size) {
        documents.get(id);
        return search.filter(new InvoiceFilter(null, null, null, null, null, null, null, null, id, page, size));
    }

    @Operation(summary = "Original file (for preview in the browser)")
    @GetMapping("/{id}/file")
    public ResponseEntity<Resource> file(@PathVariable UUID id) {
        Document doc = documents.get(id);
        Resource resource = new FileSystemResource(doc.getStoredPath());
        MediaType type = MediaTypeFactory.getMediaType(doc.getOriginalFilename()).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename(doc.getOriginalFilename(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .body(resource);
    }

    @Operation(summary = "Run the whole pipeline again for this document")
    @PostMapping("/{id}/reprocess")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public DocumentDto reprocess(@PathVariable UUID id) {
        return DocumentDto.from(documents.reprocess(id));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        documents.delete(id);
    }
}
