package com.trax.eco.repository;

import com.trax.eco.entity.ClinicWarehouse;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ClinicWarehouseRepository extends JpaRepository<ClinicWarehouse, Integer> {
    List<ClinicWarehouse> findByMedicineIdAndFactoryOrderByStockIdAsc(Integer medicineId, String factory);
    List<ClinicWarehouse> findByFactory(String factory);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM ClinicWarehouse w WHERE w.stockId = :stockId")
    Optional<ClinicWarehouse> findByIdForUpdate(@Param("stockId") Integer stockId);

    /**
     * FEFO (First Expired, First Out) with PESSIMISTIC_WRITE lock to prevent concurrent lost updates.
     * Null expiry dates are ordered last.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM ClinicWarehouse w WHERE w.medicineId = :medicineId AND w.factory = :factory " +
           "ORDER BY CASE WHEN w.expDate IS NULL THEN 1 ELSE 0 END ASC, w.expDate ASC, w.stockId ASC")
    List<ClinicWarehouse> findBatchesForDeductionFefo(@Param("medicineId") Integer medicineId, @Param("factory") String factory);

    /**
     * Latest expiry first for stock rollback (so returned qty doesn't land in the oldest expired lot).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM ClinicWarehouse w WHERE w.medicineId = :medicineId AND w.factory = :factory " +
           "ORDER BY CASE WHEN w.expDate IS NULL THEN 1 ELSE 0 END ASC, w.expDate DESC, w.stockId DESC")
    List<ClinicWarehouse> findBatchesForRollback(@Param("medicineId") Integer medicineId, @Param("factory") String factory);

    @Query("SELECT w FROM ClinicWarehouse w WHERE w.factory IS NOT NULL AND w.factory <> 'MAIN'")
    List<ClinicWarehouse> findFactoryStock();

    @Query(value = "SELECT medicine_id, SUM(quantity) as total FROM clinic_stock WHERE factory = :factory GROUP BY medicine_id", nativeQuery = true)
    List<Object[]> getBalancesGroupByMedicine(@Param("factory") String factory);
}

