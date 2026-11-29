package com.gymora.finance.domain;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** Limited to the current gym by Hibernate's tenant filter, so "the" settings row is this gym's. */
public interface FinanceSettingsRepository extends JpaRepository<FinanceSettings, UUID> {

    @Query("select f from FinanceSettings f")
    Optional<FinanceSettings> findCurrent();

    /** The gym's row, locked until the transaction ends: closings of one gym happen one at a time. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from FinanceSettings f")
    Optional<FinanceSettings> lockCurrent();
}
