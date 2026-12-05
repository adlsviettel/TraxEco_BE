package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemFabric;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ItemFabricRepository extends JpaRepository<ItemFabric, Long> {
    Optional<ItemFabric> findByItemId(Long itemId);
}

