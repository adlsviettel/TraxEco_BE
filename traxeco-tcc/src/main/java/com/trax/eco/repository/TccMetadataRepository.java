package com.trax.eco.repository;

import com.trax.eco.entity.TccMetadata;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TccMetadataRepository extends JpaRepository<TccMetadata, Long> {
    List<TccMetadata> findByCategoryAndIsActiveTrueOrderBySortOrderAsc(String category);
    List<TccMetadata> findByIsActiveTrueOrderByCategoryAscSortOrderAsc();
    java.util.Optional<TccMetadata> findFirstByCategoryAndValueIgnoreCase(String category, String value);
    java.util.Optional<TccMetadata> findByCategoryAndValueIgnoreCase(String category, String value);
}
