package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemScanLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ItemScanLogRepository extends JpaRepository<ItemScanLog, Long> {
    List<ItemScanLog> findByItemIdOrderByScannedAtDesc(Long itemId);
}

