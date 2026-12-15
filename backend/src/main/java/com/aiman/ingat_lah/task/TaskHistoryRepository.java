package com.aiman.ingat_lah.task;

import org.springframework.data.repository.Repository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

/** Save and read only. History is never updated or deleted, so this is not a {@code JpaRepository}. */
public interface TaskHistoryRepository extends Repository<TaskHistory, UUID> {

    <S extends TaskHistory> S save(S row);

    <S extends TaskHistory> List<S> saveAll(Iterable<S> rows);

    /** One task's rows, oldest first. The id breaks a tie, because ids are time-ordered. */
    @Query("select h from TaskHistory h join fetch h.changedBy where h.taskId = :taskId order by h.createdAt, h.id")
    List<TaskHistory> findTimeline(UUID taskId);
}
