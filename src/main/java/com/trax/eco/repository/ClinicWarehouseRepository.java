package com.trax.eco.repository;

import com.trax.eco.entity.ClinicWarehouse;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ClinicWarehouseRepository extends JpaRepository<ClinicWarehouse, Integer> {
    List<ClinicWarehouse> findByMedicineIdAndFactoryOrderByStockIdAsc(Integer medicineId, String factory);
    List<ClinicWarehouse> findByFactory(String factory);

    @Query("SELECT w FROM ClinicWarehouse w WHERE w.factory IN ('F1', 'F2', 'F3', 'F4')")
    List<ClinicWarehouse> findFactoryStock();

    @Query(value = "SELECT medicine_id, SUM(quantity) as total FROM clinic_stock WHERE factory = :factory GROUP BY medicine_id", nativeQuery = true)
    List<Object[]> getBalancesGroupByMedicine(@Param("factory") String factory);
}

