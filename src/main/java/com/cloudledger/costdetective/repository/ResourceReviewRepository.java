package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.ResourceReview;
import com.cloudledger.costdetective.model.ResourceReviewId;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface ResourceReviewRepository extends JpaRepository<ResourceReview, ResourceReviewId> {
    List<ResourceReview> findByAccountIdIn(Collection<Long> accountIds);
}
