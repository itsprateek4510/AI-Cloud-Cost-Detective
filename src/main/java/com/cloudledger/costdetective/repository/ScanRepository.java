package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.Scan;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ScanRepository extends JpaRepository<Scan, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Scan s where s.id = :scanId")
    Optional<Scan> lockById(@Param("scanId") Long scanId);

    @Query("""
            select s from Scan s
            where s.accountId = :accountId
              and s.status = 'completed'
              and s.id <> :scanId
              and (s.createdAt < :createdAt or (s.createdAt = :createdAt and s.id < :scanId))
            order by s.createdAt desc, s.id desc
            """)
    List<Scan> findCompletedBaseline(@Param("accountId") Long accountId,
                                     @Param("scanId") Long scanId,
                                     @Param("createdAt") OffsetDateTime createdAt,
                                     Pageable pageable);

    @Query("""
            select count(s.id) from Scan s
            where s.accountId in (select a.id from AwsAccount a where a.userId = :userId)
              and (:accountId is null or s.accountId = :accountId)
              and (:status is null or s.status = :status)
            """)
    long countHistory(@Param("userId") Long userId,
                      @Param("accountId") Long accountId,
                      @Param("status") String status);

    @Query("""
            select s from Scan s
            where s.id = :scanId
              and s.accountId in (select a.id from AwsAccount a where a.userId = :userId)
            """)
    Optional<Scan> findOwned(@Param("scanId") Long scanId, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select s from Scan s
            where s.id = :scanId
              and s.accountId in (select a.id from AwsAccount a where a.userId = :userId)
            """)
    Optional<Scan> lockOwned(@Param("scanId") Long scanId, @Param("userId") Long userId);

    boolean existsByAccountIdAndStatusIn(Long accountId, Collection<String> statuses);

    Optional<Scan> findByAccountIdAndStatus(Long accountId, String status);

    boolean existsByAccountIdAndCreatedAtBeforeAndStatus(Long accountId, OffsetDateTime cutoff, String status);

    @Query("""
            select s from Scan s
            where s.accountId in :accountIds
              and s.id in (select max(s2.id) from Scan s2 where s2.accountId in :accountIds group by s2.accountId)
            """)
    List<Scan> findLatestByAccountIds(@Param("accountIds") Collection<Long> accountIds);

    @Query("""
            select s from Scan s
            where s.accountId in :accountIds and s.status = :status
              and s.id in (select max(s2.id) from Scan s2
                           where s2.accountId in :accountIds and s2.status = :status
                           group by s2.accountId)
            """)
    List<Scan> findLatestCompletedByAccountIds(@Param("accountIds") Collection<Long> accountIds,
                                               @Param("status") String status);

    @Query(value = "select id from scans where status = 'pending' order by id limit 1 for update skip locked",
            nativeQuery = true)
    Long lockNextPendingId();

    @Modifying
    @Query("""
            update Scan s set s.status = 'running', s.progress = 5, s.startedAt = :now
            where s.id = :scanId and s.status = 'pending'
            """)
    int claim(@Param("scanId") Long scanId, @Param("now") OffsetDateTime now);

    @Modifying
    @Query("""
            update Scan s set s.status = 'failed', s.errorMessage = :message, s.completedAt = :now
            where s.id = :scanId and s.status in ('pending', 'running')
            """)
    int fail(@Param("scanId") Long scanId, @Param("message") String message, @Param("now") OffsetDateTime now);

    @Modifying
    @Query("update Scan s set s.progress = :progress where s.id = :scanId and s.status = 'running'")
    int updateProgress(@Param("scanId") Long scanId, @Param("progress") int progress);

    List<Scan> findByStatusAndStartedAtBefore(String status, OffsetDateTime cutoff);

    @Query("""
            select s from Scan s
            where s.status = 'running'
              and coalesce(s.startedAt, s.createdAt) < :cutoff
            """)
    List<Scan> findRunningStartedBefore(@Param("cutoff") OffsetDateTime cutoff);

    List<Scan> findByStatusAndCreatedAtBefore(String status, OffsetDateTime cutoff);

    @Query("select s.id from Scan s where s.status in ('completed', 'failed') and s.completedAt < :cutoff")
    List<Long> findTerminalIdsCompletedBefore(@Param("cutoff") OffsetDateTime cutoff);
}
