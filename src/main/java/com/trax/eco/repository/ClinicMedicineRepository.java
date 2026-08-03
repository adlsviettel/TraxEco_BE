package com.trax.eco.repository;

import com.trax.eco.entity.ClinicMedicine;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicMedicineRepository extends JpaRepository<ClinicMedicine, Integer> {
    List<ClinicMedicine> findAllByOrderByMedicineNameAsc();
}
