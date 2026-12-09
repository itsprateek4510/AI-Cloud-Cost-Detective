package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.ScheduledRun;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class ScheduledRunQueryRepository {

    @PersistenceContext
    private EntityManager entityManager;

    public List<ScheduledRun> history(Long accountId, int limit, int offset) {
        return entityManager.createQuery("""
                        select r from ScheduledRun r
                        where r.accountId = :accountId
                        order by r.scheduledFor desc, r.id desc
                        """, ScheduledRun.class)
                .setParameter("accountId", accountId)
                .setFirstResult(offset)
                .setMaxResults(limit)
                .getResultList();
    }
}
