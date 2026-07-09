package com.trax.eco.rdml.repository;

import com.trax.eco.rdml.entity.ItemScanLog;
import com.trax.eco.rdml.dto.ScanLogDto;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

public interface ItemScanLogRepository extends JpaRepository<ItemScanLog, Long> {
    List<ItemScanLog> findByItemIdOrderByScannedAtDesc(Long itemId);

    @Query("SELECT new com.trax.eco.rdml.dto.ScanLogDto(" +
           "l.id, i.id, i.itemCode, i.name, i.itemType, l.qtyChanged, l.holder, l.note, l.scannedAt, l.action, l.photoUrl) " +
           "FROM ItemScanLog l JOIN l.item i " +
           "WHERE (:startDate IS NULL OR l.scannedAt >= :startDate) " +
           "  AND (:endDate IS NULL OR l.scannedAt <= :endDate) " +
           "  AND (:itemType IS NULL OR :itemType = '' OR i.itemType = :itemType) " +
           "  AND (:actionType IS NULL OR :actionType = '' OR " +
           "       (:actionType = 'IN' AND l.qtyChanged > 0) OR " +
           "       (:actionType = 'OUT' AND (l.qtyChanged < 0 OR l.action = 'SCAN_OUT'))) " +
           "  AND (:keyword IS NULL OR :keyword = '' OR " +
           "       LOWER(l.holder) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           "       LOWER(i.name) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           "       LOWER(i.itemCode) LIKE LOWER(CONCAT('%', :keyword, '%')) OR " +
           "       LOWER(l.note) LIKE LOWER(CONCAT('%', :keyword, '%'))) " +
           "ORDER BY l.scannedAt DESC")
    List<ScanLogDto> searchLogs(
            @Param("startDate") LocalDateTime startDate,
            @Param("endDate") LocalDateTime endDate,
            @Param("itemType") String itemType,
            @Param("actionType") String actionType,
            @Param("keyword") String keyword);

    List<ItemScanLog> findTop20ByOrderByScannedAtDesc();
}

