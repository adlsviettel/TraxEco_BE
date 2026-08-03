package com.trax.eco.repository;

import com.trax.eco.entity.CooConsumptionData;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface CooConsumptionDataRepository extends JpaRepository<CooConsumptionData, Long> {
}
