package com.trax.eco.repository;

import com.trax.eco.entity.ClinicSupplier;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicSupplierRepository extends JpaRepository<ClinicSupplier, Integer> {
    List<ClinicSupplier> findByIsActiveTrue();
}
