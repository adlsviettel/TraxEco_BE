package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemAccessory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ItemAccessoryRepository extends JpaRepository<ItemAccessory, Long> {
}
