package com.trax.eco.repository;

import com.trax.eco.entity.ClinicHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClinicHistoryRepository extends JpaRepository<ClinicHistory, Integer> {
    List<ClinicHistory> findAllByOrderByVisitDateDesc();
    List<ClinicHistory> findByFactoryOrderByVisitDateDesc(String factory);
    List<ClinicHistory> findByEmployeeCodeOrderByVisitDateDesc(String employeeCode);
    List<ClinicHistory> findByFactoryOrderByVisitDateDesc(String factory, org.springframework.data.domain.Pageable pageable);
    List<ClinicHistory> findByEmployeeCodeOrderByVisitDateDesc(String employeeCode, org.springframework.data.domain.Pageable pageable);
    Optional<ClinicHistory> findByVisitCode(String visitCode);
    
    // Auto-generate code support
    long countByVisitDateBetween(java.util.Date start, java.util.Date end);
}
