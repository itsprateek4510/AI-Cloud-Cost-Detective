package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.WeeklyDelivery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WeeklyDeliveryRepository extends JpaRepository<WeeklyDelivery, Long> {

    Optional<WeeklyDelivery> findByAccountIdAndWeekStart(Long accountId, LocalDate weekStart);

    List<WeeklyDelivery> findByStatusOrderByIdAsc(String status);

    List<WeeklyDelivery> findByStatusInOrderByIdAsc(Collection<String> statuses);

    Optional<WeeklyDelivery> findByScanId(Long scanId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update WeeklyDelivery d set d.status = 'running' where d.id = :id and d.status = 'pending'")
    int claim(@Param("id") Long id);

    @Modifying
    @Query("""
            update WeeklyDelivery d
               set d.status = 'failed', d.errorMessage = :message
             where d.scanId in :scanIds and d.status in ('pending', 'running')
            """)
    int failForScans(@Param("scanIds") Collection<Long> scanIds, @Param("message") String message);

    @Query("""
            select d from WeeklyDelivery d
             where d.status in ('pending', 'running')
               and d.scanId in (
                   select s.id from Scan s
                    where s.status in ('completed', 'failed')
                      and coalesce(s.completedAt, s.createdAt) < :cutoff
               )
            """)
    List<WeeklyDelivery> findUnconfirmedBefore(@Param("cutoff") OffsetDateTime cutoff);
}
