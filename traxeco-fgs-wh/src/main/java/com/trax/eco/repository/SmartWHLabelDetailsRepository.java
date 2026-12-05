package com.trax.eco.repository;

import com.trax.eco.entity.SmartWHLabelDetails;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface SmartWHLabelDetailsRepository extends JpaRepository<SmartWHLabelDetails, Integer> {
}
