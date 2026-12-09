package com.cloudledger.costdetective.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.OffsetDateTime;
import java.util.Map;

/** Cached Cost Explorer response. One row per AWS connection. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "cost_cache")
public class CostCache {

    @Id
    @Column(name = "account_id", nullable = false)
    private Long accountId;

    @Column(name = "role_arn", nullable = false, length = 2048)
    private String roleArn;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false)
    private Map<String, Object> content;

    @Column(name = "expires_at", nullable = false)
    private OffsetDateTime expiresAt;
}
