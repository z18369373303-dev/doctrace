package com.sdmu.kb.chat;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface QaRecordRepository extends JpaRepository<QaRecord, Long> {

    long countByUserIdAndCreatedAtAfter(Long userId, LocalDateTime after);

    long countByCreatedAtAfter(LocalDateTime after);

    List<QaRecord> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<QaRecord> findTop200ByOrderByCreatedAtDesc();

    List<QaRecord> findTop5ByOrderByCreatedAtDesc();

    @Query(value = "SELECT question, COUNT(*) AS total FROM qa_record "
            + "WHERE created_at >= :since GROUP BY question ORDER BY total DESC LIMIT :limit",
            nativeQuery = true)
    List<Object[]> findHotQuestions(@Param("since") LocalDateTime since, @Param("limit") int limit);
}
