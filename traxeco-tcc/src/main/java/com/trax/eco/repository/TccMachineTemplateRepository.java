package com.trax.eco.repository;

import com.trax.eco.entity.TccMachineTemplate;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface TccMachineTemplateRepository extends JpaRepository<TccMachineTemplate, Long> {
    
    @Query(value = "SELECT * FROM TCC_MachineTemplates WHERE IsActive = 1", nativeQuery = true)
    List<TccMachineTemplate> findByIsActiveTrue();
    
    @Query(value = "SELECT * FROM TCC_MachineTemplates WHERE Factory = :factory AND IsActive = 1", nativeQuery = true)
    List<TccMachineTemplate> findByFactoryAndIsActiveTrue(String factory);

    @Query(value = "SELECT TOP 1 * FROM TCC_MachineTemplates WHERE REPLACE(REPLACE(Factory, ' ', ''), '-', '') = REPLACE(REPLACE(:factory, ' ', ''), '-', '') AND MachineType = :machineType AND MachineDimension = :machineDimension", nativeQuery = true)
    java.util.Optional<TccMachineTemplate> findFirstByFactoryAndMachineTypeAndMachineDimension(
            @org.springframework.data.repository.query.Param("factory") String factory, 
            @org.springframework.data.repository.query.Param("machineType") String machineType, 
            @org.springframework.data.repository.query.Param("machineDimension") String machineDimension);
}
