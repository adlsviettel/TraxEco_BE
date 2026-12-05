package com.trax.eco.repository;

import com.trax.eco.entity.TccAppConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface TccAppConfigRepository extends JpaRepository<TccAppConfig, String> {
}
