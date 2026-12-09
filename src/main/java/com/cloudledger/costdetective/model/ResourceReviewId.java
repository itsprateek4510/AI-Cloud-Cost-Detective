package com.cloudledger.costdetective.model;

import lombok.AllArgsConstructor;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.io.Serializable;

@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode
public class ResourceReviewId implements Serializable {
    private Long accountId;
    private String resourceKey;
}
