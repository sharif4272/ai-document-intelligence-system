package com.docintel.api;

import com.docintel.api.dto.Dtos.InvoiceDetailDto;
import com.docintel.common.NotFoundException;
import com.docintel.document.Document;
import com.docintel.document.DocumentPageRepository;
import com.docintel.document.DocumentService;
import com.docintel.document.DocumentService.UploadOutcome;
import com.docintel.document.DocumentStatus;
import com.docintel.document.FileType;
import com.docintel.invoice.InvoiceService;
import com.docintel.jobs.ProcessingEventRepository;
import com.docintel.jobs.StatsService;
import com.docintel.search.SearchService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** REST endpoints (web layer only; services are mocked). */
@WebMvcTest(controllers = {DocumentController.class, InvoiceController.class, SearchController.class, SystemController.class})
class ApiTest {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    DocumentService documentService;
    @MockitoBean
    DocumentPageRepository pageRepository;
    @MockitoBean
    ProcessingEventRepository eventRepository;
    @MockitoBean
    SearchService searchService;
    @MockitoBean
    InvoiceService invoiceService;
    @MockitoBean
    StatsService statsService;

    @Test
    void uploadReturns202WithPerFileOutcome() throws Exception {
        UUID id = UUID.randomUUID();
        when(documentService.upload(anyList())).thenReturn(List.of(
                new UploadOutcome(id, "a.pdf", DocumentStatus.QUEUED, false, null),
                new UploadOutcome(null, "virus.exe", null, false, "Unsupported or unrecognised file type")));

        mvc.perform(multipart("/api/documents")
                        .file(new MockMultipartFile("files", "a.pdf", "application/pdf", "%PDF-1.7".getBytes()))
                        .file(new MockMultipartFile("files", "virus.exe", "application/octet-stream", "MZ".getBytes())))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$[0].documentId").value(id.toString()))
                .andExpect(jsonPath("$[1].error").exists());
    }

    @Test
    void statusEndpointForPolling() throws Exception {
        Document doc = new Document();
        doc.setFileType(FileType.PDF);
        doc.setStatus(DocumentStatus.PROCESSING);
        doc.setStage("EXTRACTING");
        doc.setProgress(64);
        UUID id = UUID.randomUUID();
        when(documentService.get(id)).thenReturn(doc);

        mvc.perform(get("/api/documents/{id}/status", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stage").value("EXTRACTING"))
                .andExpect(jsonPath("$.progress").value(64));
    }

    @Test
    void unknownDocumentIs404ProblemDetail() throws Exception {
        UUID id = UUID.randomUUID();
        when(documentService.get(id)).thenThrow(new NotFoundException("Document " + id + " not found"));

        mvc.perform(get("/api/documents/{id}", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Document " + id + " not found"));
    }

    @Test
    void invalidUuidIs400() throws Exception {
        mvc.perform(get("/api/documents/not-a-uuid")).andExpect(status().isBadRequest());
    }

    @Test
    void correctionIsAccepted() throws Exception {
        UUID id = UUID.randomUUID();
        InvoiceDetailDto dto = new InvoiceDetailDto(id, UUID.randomUUID(), "a.pdf", 1, 1, 1, "LLM", "VALIDATED",
                "INV-1", null, "Acme", null, "USD", null, null, new BigDecimal("115.00"), 1.0, Map.of(),
                null, null, List.of(), List.of(), List.of(), null, null, null, null);
        when(invoiceService.correct(eq(id), any())).thenReturn(dto);

        mvc.perform(patch("/api/invoices/{id}", id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fields\": {\"total\": \"115.00\"}, \"correctedBy\": \"shan\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("VALIDATED"))
                .andExpect(jsonPath("$.total").value(115.00));
    }

    @Test
    void invalidSearchModeIs400() throws Exception {
        mvc.perform(get("/api/search").param("q", "acme").param("mode", "magic"))
                .andExpect(status().isBadRequest());
    }
}
