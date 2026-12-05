package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.SystemOption;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface SystemOptionRepository extends JpaRepository<SystemOption, Long> {
    
    List<SystemOption> findByCategoryAndIsActiveTrueOrderByOptionValueAsc(String category);
    
    Optional<SystemOption> findByCategoryAndOptionValue(String category, String optionValue);
}
