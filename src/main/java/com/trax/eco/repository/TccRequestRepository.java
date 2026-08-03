package com.trax.eco.repository;

import com.trax.eco.entity.TccRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TccRequestRepository extends JpaRepository<TccRequest, Long> {

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"customerEntity", "factoryEntity", "sampleStageEntity", "machineTemplateEntity"})
    Optional<TccRequest> findByRequestId(String requestId);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"customerEntity", "factoryEntity", "sampleStageEntity", "machineTemplateEntity"})
    List<TccRequest> findAll();

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"customerEntity", "factoryEntity", "sampleStageEntity", "machineTemplateEntity"})
    @Query("SELECT t FROM TccRequest t " +
           "LEFT JOIN t.customerEntity c " +
           "LEFT JOIN t.factoryEntity f " +
           "WHERE (:customer IS NULL OR c.value = :customer) AND " +
           "(:factory IS NULL OR f.value = :factory) AND " +
           "(:season IS NULL OR t.season = :season) AND " +
           "(:status IS NULL OR t.status = :status) AND " +
           "(:fromDate IS NULL OR t.createdAt >= :fromDate) AND " +
           "(:toDate IS NULL OR t.createdAt <= :toDate) " +
           "ORDER BY t.createdAt DESC")
    List<TccRequest> findFiltered(
            @Param("customer") String customer,
            @Param("factory") String factory,
            @Param("season") String season,
            @Param("status") String status,
            @Param("fromDate") java.time.LocalDateTime fromDate,
            @Param("toDate") java.time.LocalDateTime toDate
    );
    
    // For generating new requestId
    @Query(value = "SELECT TOP 1 RequestId FROM TCC_Requests WHERE MonthYear = :monthYear ORDER BY Id DESC", nativeQuery = true)
    Optional<String> findLastRequestIdByMonthYear(@Param("monthYear") String monthYear);

    @Query("SELECT COUNT(t) FROM TccRequest t " +
           "WHERE t.factoryEntity.value = :factoryName " +
           "AND t.createdAt >= :startDate AND t.createdAt <= :endDate " +
           "AND t.status NOT IN ('Cancelled', 'Deleted', 'Rejected') " +
           "AND (t.queueStatus IS NULL OR t.queueStatus = 'Approved')")
    long countActiveRequestsByFactoryAndCreatedDate(@Param("factoryName") String factoryName, @Param("startDate") java.time.LocalDateTime startDate, @Param("endDate") java.time.LocalDateTime endDate);

    @Query("SELECT COUNT(t) FROM TccRequest t " +
           "WHERE t.factoryEntity.value = :factoryName " +
           "AND t.expectedDeliveryDate = :deliveryDate " +
           "AND t.status NOT IN ('Cancelled', 'Deleted', 'Rejected') " +
           "AND (t.queueStatus IS NULL OR t.queueStatus = 'Approved')")
    long countActiveRequestsByFactoryAndDeliveryDate(@Param("factoryName") String factoryName, @Param("deliveryDate") java.time.LocalDate deliveryDate);

    @org.springframework.data.jpa.repository.EntityGraph(attributePaths = {"customerEntity", "factoryEntity", "sampleStageEntity", "machineTemplateEntity"})
    List<TccRequest> findByQueueStatusOrderByCreatedAtDesc(String queueStatus);
}
