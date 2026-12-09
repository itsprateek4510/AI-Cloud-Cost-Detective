package com.cloudledger.costdetective.repository;

import com.cloudledger.costdetective.model.StoredReport;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StoredReportRepository extends JpaRepository<StoredReport, Long> {
    Optional<StoredReport> findByScanId(Long scanId);
}
