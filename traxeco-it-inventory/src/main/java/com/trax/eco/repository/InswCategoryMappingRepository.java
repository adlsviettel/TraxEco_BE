package com.trax.eco.repository;

import com.trax.eco.entity.InswCategoryMapping;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface InswCategoryMappingRepository extends JpaRepository<InswCategoryMapping, Long> {
}
