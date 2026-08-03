package com.trax.eco.repository;

import com.trax.eco.entity.ClinicMedicineGroup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicMedicineGroupRepository extends JpaRepository<ClinicMedicineGroup, Integer> {
    List<ClinicMedicineGroup> findAllByOrderByGroupNameAsc();
}
