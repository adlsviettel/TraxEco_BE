package com.trax.eco.repository;

import com.trax.eco.entity.Customer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface CustomerRepository extends JpaRepository<Customer, Integer> {
    // Returns all customers ordered by name
    List<Customer> findAllByOrderByCustmNameAsc();
}
