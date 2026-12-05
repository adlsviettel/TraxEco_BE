package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface ItemProductRepository extends JpaRepository<ItemProduct, Long> {
}
