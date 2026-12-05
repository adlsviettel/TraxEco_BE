package com.trax.eco.repository;

import com.trax.eco.entity.ClinicHistoryMed;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicHistoryMedRepository extends JpaRepository<ClinicHistoryMed, Integer> {
    List<ClinicHistoryMed> findByVisitId(Integer visitId);
    List<ClinicHistoryMed> findByVisitIdIn(java.util.Collection<Integer> visitIds);
}
