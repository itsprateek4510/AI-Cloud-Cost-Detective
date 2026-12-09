package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.ScheduledRun;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ScheduledRunRepository extends JpaRepository<ScheduledRun, Long> {

    List<ScheduledRun> findByAccountIdOrderByScheduledForDescIdDesc(Long accountId, Pageable pageable);

    long countByAccountId(Long accountId);

    List<ScheduledRun> findByStatusInAndDeliveryStatus(Collection<String> statuses, String deliveryStatus);

    Optional<ScheduledRun> findByScanId(Long scanId);

    boolean existsByAccountIdAndScheduledFor(Long accountId, OffsetDateTime scheduledFor);

    @Query("""
            select r from ScheduledRun r
            where r.status in ('pending', 'running')
              and r.scanId in (
                  select s.id from Scan s
                  where s.status in ('completed', 'failed')
                    and coalesce(s.completedAt, s.createdAt) < :cutoff
              )
            """)
    List<ScheduledRun> findInterrupted(@Param("cutoff") OffsetDateTime cutoff);
}
