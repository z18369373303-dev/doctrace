package com.sdmu.kb.document;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

public interface KbChunkRepository extends JpaRepository<KbChunk, Long> {

    List<KbChunk> findByDocumentIdOrderByChunkIndexAsc(Long documentId);

    @Transactional
    void deleteByDocumentId(Long documentId);

    long countByDocumentId(Long documentId);

    KbChunk findBySegmentId(String segmentId);
}
