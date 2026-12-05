package com.trax.eco.repository;

import com.trax.eco.entity.ClinicEmployee;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface ClinicEmployeeRepository extends JpaRepository<ClinicEmployee, String> {
    Optional<ClinicEmployee> findByGlobalId(String globalId);
    Optional<ClinicEmployee> findByCode(String code);
}
