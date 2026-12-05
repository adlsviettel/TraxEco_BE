package com.trax.eco.repository;

import com.trax.eco.entity.ClinicStockImport;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicStockImportRepository extends JpaRepository<ClinicStockImport, Integer> {
    List<ClinicStockImport> findByFactory(String factory);
    List<ClinicStockImport> findAllByOrderByImportDateDesc();
}

