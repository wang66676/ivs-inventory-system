package com.ivs.app.finance;

import org.springframework.data.jpa.repository.JpaRepository;

public interface FinanceIntegrationCursorRepository extends JpaRepository<FinanceIntegrationCursor, String> {
}