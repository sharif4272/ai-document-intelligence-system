package com.docintel.jobs;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProcessingEventRepository extends JpaRepository<ProcessingEvent, Long> {

    List<ProcessingEvent> findByDocumentIdOrderByCreatedAtAscIdAsc(UUID documentId);
}
