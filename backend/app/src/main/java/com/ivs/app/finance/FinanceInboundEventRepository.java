package com.ivs.app.finance;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinanceInboundEventRepository extends JpaRepository<FinanceInboundEvent, UUID> {
    Optional<FinanceInboundEvent> findByEventId(String eventId);
    boolean existsByEventId(String eventId);
    List<FinanceInboundEvent> findAllByOrderByReceivedAtDesc();
}