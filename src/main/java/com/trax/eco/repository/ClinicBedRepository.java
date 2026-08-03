package com.trax.eco.repository;

import com.trax.eco.entity.ClinicBed;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ClinicBedRepository extends JpaRepository<ClinicBed, Integer> {
}
