package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemPattern;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ItemPatternRepository extends JpaRepository<ItemPattern, Long> {
}
