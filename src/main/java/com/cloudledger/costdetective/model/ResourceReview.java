package com.cloudledger.costdetective.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.OffsetDateTime;

/** Owner-reported remediation state for a resource, preserved across scans. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "resource_reviews")
@IdClass(ResourceReviewId.class)
public class ResourceReview {

    public static final String OPEN = "open";
    public static final String IN_PROGRESS = "in_progress";
    public static final String RESOLVED = "resolved";
    public static final String DISMISSED = "dismissed";

    @Id
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Id
    @Column(name = "resource_key", nullable = false, length = 64)
    private String resourceKey;

    @Column(nullable = false, length = 16)
    private String status = OPEN;

    @Column(nullable = false, length = 120)
    private String owner = "";

    @Column(nullable = false, columnDefinition = "text")
    private String note = "";

    @Column(nullable = false)
    private Integer revision = 1;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public ResourceReview(Long accountId, String resourceKey) {
        this.accountId = accountId;
        this.resourceKey = resourceKey;
    }
}
