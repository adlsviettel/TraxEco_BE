package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.Item;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface ItemRepository extends JpaRepository<Item, Long>, JpaSpecificationExecutor<Item> {

    Optional<Item> findByQrCodeAndIsDeletedFalse(UUID qrCode);
    Optional<Item> findByIdAndIsDeletedFalse(Long id);
    
    Optional<Item> findByParentIdAndItemTypeAndIsDeletedFalse(Long parentId, String itemType);
    boolean existsByParentIdAndItemTypeAndIsDeletedFalse(Long parentId, String itemType);
    List<Item> findByParentIdAndIsDeletedFalse(Long parentId);
    boolean existsByItemCodeAndItemTypeAndIsDeletedFalse(String itemCode, String itemType);
    boolean existsByItemCodeAndItemTypeAndIdNotAndIsDeletedFalse(String itemCode, String itemType, Long id);
}

