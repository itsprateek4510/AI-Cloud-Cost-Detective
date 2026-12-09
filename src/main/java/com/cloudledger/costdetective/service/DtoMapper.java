package com.cloudledger.costdetective.service;

import com.cloudledger.costdetective.dto.ScanDtos.FindingResponse;
import com.cloudledger.costdetective.model.Finding;

public final class DtoMapper {

    private DtoMapper() {
    }

    public static FindingResponse finding(Finding finding) {
        return new FindingResponse(
                finding.getId(),
                finding.getRuleId(),
                finding.getResourceId(),
                finding.getResourceType(),
                finding.getRegion(),
                finding.getSeverity(),
                finding.getTitle(),
                finding.getDescription(),
                finding.getSavingsMonthly(),
                finding.getDetails());
    }
}
