package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.Finding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface FindingRepository extends JpaRepository<Finding, Long> {

    List<Finding> findByScanIdOrderBySavingsMonthlyDescIdAsc(Long scanId);

    List<Finding> findByScanIdOrderByIdAsc(Long scanId);

    List<Finding> findByScanIdInOrderBySavingsMonthlyDescIdAsc(Collection<Long> scanIds);

    @Query("select coalesce(sum(f.savingsMonthly), 0) from Finding f where f.scanId = :scanId")
    BigDecimal sumSavings(@Param("scanId") Long scanId);

    long countByScanId(Long scanId);

    @Modifying
    @Query("delete from Finding f where f.scanId = :scanId")
    int deleteByScanId(@Param("scanId") Long scanId);

    @Query("""
            select f, a.id from Finding f
            join Scan s on s.id = f.scanId
            join AwsAccount a on a.id = s.accountId
            where f.id = :findingId and a.userId = :userId
            """)
    Optional<Object[]> findOwnedWithAccount(@Param("findingId") Long findingId, @Param("userId") Long userId);
}
