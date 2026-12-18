package com.sdmu.kb.async;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface AsyncTaskRepository extends JpaRepository<AsyncTask, Long> {

    Optional<AsyncTask> findByTaskTypeAndEntityId(AsyncTask.TaskType type, Long entityId);

    /** 服务重启时扫描需要重发的任务 */
    List<AsyncTask> findByStatusIn(List<AsyncTask.Status> statuses);

    /** 死信消费者扫描到期重试的任务 */
    List<AsyncTask> findByStatusAndNextRetryTimeBefore(AsyncTask.Status status, LocalDateTime before);

    @Modifying
    @Query("UPDATE AsyncTask t SET t.status = :status, t.updatedAt = :now WHERE t.id = :id AND t.status <> 'PROCESSING'")
    int tryMarkPending(Long id, AsyncTask.Status status, LocalDateTime now);

    long countByStatus(AsyncTask.Status status);
}
