package com.ivs.app.finance;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinanceExceptionTaskRepository extends JpaRepository<FinanceExceptionTask, UUID> {
    List<FinanceExceptionTask> findAllByOrderByCreatedAtDesc();

    List<FinanceExceptionTask> findByStatusOrderByCreatedAtDesc(String status);

    Optional<FinanceExceptionTask> findFirstByEventIdAndEventTypeOrderByCreatedAtDesc(String eventId, String eventType);

    Optional<FinanceExceptionTask> findFirstByApplicationIdAndStatusOrderByCreatedAtDesc(UUID applicationId, String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from FinanceExceptionTask t where t.id = :id")
    Optional<FinanceExceptionTask> findByIdForUpdate(@Param("id") UUID id);
}
