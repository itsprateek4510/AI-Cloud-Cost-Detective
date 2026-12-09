package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.Scan;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Offset-based scan history. Spring Data's Pageable only models page numbers;
 * the public API exposes an arbitrary offset, so the query is built here.
 */
@Repository
public class ScanQueryRepository {

    @PersistenceContext
    private EntityManager entityManager;

    public List<Object[]> history(Long userId, Long accountId, String status, int limit, int offset) {
        String jpql = """
                select s, count(f.id), coalesce(sum(f.savingsMonthly), 0)
                from Scan s
                left join Finding f on f.scanId = s.id
                where s.accountId in (select a.id from AwsAccount a where a.userId = :userId)
                  and (:accountId is null or s.accountId = :accountId)
                  and (:status is null or s.status = :status)
                group by s.id
                order by s.createdAt desc, s.id desc
                """;
        return entityManager.createQuery(jpql, Object[].class)
                .setParameter("userId", userId)
                .setParameter("accountId", accountId)
                .setParameter("status", status)
                .setFirstResult(offset)
                .setMaxResults(limit)
                .getResultList();
    }

    public List<Scan> latestByAccountIds(List<Long> accountIds) {
        if (accountIds.isEmpty()) {
            return List.of();
        }
        List<Scan> rows = entityManager.createQuery("""
                        select s from Scan s
                        where s.accountId in :ids
                        order by s.createdAt desc, s.id desc
                        """, Scan.class)
                .setParameter("ids", accountIds)
                .getResultList();
        return newestPerAccount(rows);
    }

    public List<Scan> latestCompletedByAccountIds(List<Long> accountIds) {
        if (accountIds.isEmpty()) {
            return List.of();
        }
        List<Scan> rows = entityManager.createQuery("""
                        select s from Scan s
                        where s.accountId in :ids and s.status = 'completed'
                        order by s.createdAt desc, s.id desc
                        """, Scan.class)
                .setParameter("ids", accountIds)
                .getResultList();
        return newestPerAccount(rows);
    }

    private static List<Scan> newestPerAccount(List<Scan> ordered) {
        Map<Long, Scan> newest = new LinkedHashMap<>();
        for (Scan scan : ordered) {
            newest.putIfAbsent(scan.getAccountId(), scan);
        }
        return List.copyOf(newest.values());
    }
}
