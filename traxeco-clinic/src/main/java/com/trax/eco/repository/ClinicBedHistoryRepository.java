package com.trax.eco.repository;

import com.trax.eco.entity.ClinicBedHistory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Date;
import java.util.List;

@Repository
public interface ClinicBedHistoryRepository extends JpaRepository<ClinicBedHistory, Integer> {

    @Query("SELECT h FROM ClinicBedHistory h WHERE " +
           "(:factory IS NULL OR :factory = '' OR h.factory = :factory) AND " +
           "(cast(:fromDate as date) IS NULL OR h.admitTime >= :fromDate) AND " +
           "(cast(:toDate as date) IS NULL OR h.admitTime <= :toDate) " +
           "ORDER BY h.admitTime DESC")
    List<ClinicBedHistory> filterHistory(
            @Param("factory") String factory,
            @Param("fromDate") Date fromDate,
            @Param("toDate") Date toDate);
}
