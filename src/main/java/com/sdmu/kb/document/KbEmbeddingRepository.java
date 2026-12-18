package com.sdmu.kb.document;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface KbEmbeddingRepository extends JpaRepository<KbEmbedding, Long> {

    List<KbEmbedding> findByDocumentId(Long documentId);

    Optional<KbEmbedding> findByChunkId(Long chunkId);

    @Transactional
    void deleteByDocumentId(Long documentId);
}
