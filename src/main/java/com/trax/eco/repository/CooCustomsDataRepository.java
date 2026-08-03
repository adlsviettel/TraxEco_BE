package com.trax.eco.repository;

import com.trax.eco.entity.CooCustomsData;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CooCustomsDataRepository extends JpaRepository<CooCustomsData, Long> {
}
