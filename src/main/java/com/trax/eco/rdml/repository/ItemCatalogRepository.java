package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemCatalog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ItemCatalogRepository extends JpaRepository<ItemCatalog, Long> {
}
