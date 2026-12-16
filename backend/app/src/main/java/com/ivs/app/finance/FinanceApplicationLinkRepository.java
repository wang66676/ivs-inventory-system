package com.ivs.app.finance;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinanceApplicationLinkRepository extends JpaRepository<FinanceApplicationLink, UUID> {
    Optional<FinanceApplicationLink> findByApplicationNo(String applicationNo);

    Optional<FinanceApplicationLink> findBySalesOrderIdAndVin(UUID salesOrderId, String vin);

    Optional<FinanceApplicationLink> findFirstByFinanceOrderNoAndVinOrderByCreatedAtDesc(String financeOrderNo, String vin);

    Optional<FinanceApplicationLink> findFirstByFinanceOrderNoOrderByCreatedAtDesc(String financeOrderNo);

    List<FinanceApplicationLink> findBySalesOrderIdOrderByCreatedAtDesc(UUID salesOrderId);

    List<FinanceApplicationLink> findAllByOrderByCreatedAtDesc();

    List<FinanceApplicationLink> findByDisbursementStatusAndDisbursementReceiptIdIsNull(String disbursementStatus);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from FinanceApplicationLink l where l.id = :id")
    Optional<FinanceApplicationLink> findByIdForUpdate(@Param("id") UUID id);
}
