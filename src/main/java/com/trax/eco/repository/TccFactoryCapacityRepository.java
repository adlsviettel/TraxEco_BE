package com.trax.eco.repository;

import com.trax.eco.entity.TccFactoryCapacity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface TccFactoryCapacityRepository extends JpaRepository<TccFactoryCapacity, Long> {
    
    Optional<TccFactoryCapacity> findByFactoryNameIgnoreCase(String factoryName);

    Optional<TccFactoryCapacity> findByFactoryNameIgnoreCaseAndIsActiveTrue(String factoryName);
    
    List<TccFactoryCapacity> findByIsActiveTrueOrderByFactoryNameAsc();
}
