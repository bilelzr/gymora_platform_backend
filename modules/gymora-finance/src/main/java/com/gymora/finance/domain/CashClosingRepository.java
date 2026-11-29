package com.gymora.finance.domain;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** All queries are limited to the current gym by Hibernate's tenant filter. */
public interface CashClosingRepository extends JpaRepository<CashClosing, UUID> {

    Optional<CashClosing> findFirstByOrderByClosedAtDesc();

    Page<CashClosing> findAllByOrderByClosedAtDesc(Pageable pageable);
}
