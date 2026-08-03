package com.trax.eco.repository;

import com.trax.eco.entity.ClinicSick;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicSickRepository extends JpaRepository<ClinicSick, Integer> {
    List<ClinicSick> findAllByOrderByDiseaseNameAsc();
}
