package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.CostCache;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CostCacheRepository extends JpaRepository<CostCache, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from CostCache c where c.accountId = :accountId")
    Optional<CostCache> lockByAccountId(@Param("accountId") Long accountId);
}
