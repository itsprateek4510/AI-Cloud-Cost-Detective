package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.AccountAutomation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

public interface AccountAutomationRepository extends JpaRepository<AccountAutomation, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AccountAutomation a where a.accountId = :accountId")
    Optional<AccountAutomation> lockByAccountId(@Param("accountId") Long accountId);

    @Query("select a.accountId from AccountAutomation a where a.enabled = true and a.nextRunAt <= :now")
    List<Long> findDueAccountIds(@Param("now") OffsetDateTime now);
}
