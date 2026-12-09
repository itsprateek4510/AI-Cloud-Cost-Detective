package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.AwsAccount;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface AwsAccountRepository extends JpaRepository<AwsAccount, Long> {

    List<AwsAccount> findByUserIdOrderByIdAsc(Long userId);

    Optional<AwsAccount> findByIdAndUserId(Long id, Long userId);

    List<AwsAccount> findByIdIn(Collection<Long> ids);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AwsAccount a where a.id = :id and a.userId = :userId")
    Optional<AwsAccount> findLockedByIdAndUserId(@Param("id") Long id, @Param("userId") Long userId);

    @Query("select a.id from AwsAccount a where a.userId = :userId and a.id = :id")
    Optional<Long> findOwnedId(@Param("id") Long id, @Param("userId") Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from AwsAccount a where a.id = :id")
    Optional<AwsAccount> lockById(@Param("id") Long id);

    @Query("""
            select a from AwsAccount a
             where a.userId in :userIds
               and a.verifiedAt is not null
               and a.roleArn is not null
            order by a.id asc
            """)
    List<AwsAccount> findWeeklyEligible(@Param("userIds") Collection<Long> userIds);
}
