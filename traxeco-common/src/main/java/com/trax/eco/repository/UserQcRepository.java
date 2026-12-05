package com.trax.eco.repository;

import com.trax.eco.entity.UserQc;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserQcRepository extends JpaRepository<UserQc, String> {
    Optional<UserQc> findByEmployeeCode(String employeeCode);
}
