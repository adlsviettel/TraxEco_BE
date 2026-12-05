package com.trax.eco.controller;

import com.trax.eco.entity.Customer;
import com.trax.eco.repository.CustomerRepository;
import com.trax.eco.payload.response.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/customers")

public class CustomerController {

    @Autowired
    private CustomerRepository customerRepository;

    @GetMapping
    public ResponseEntity<ApiResponse<List<Customer>>> getAllCustomers() {
        List<Customer> customers = customerRepository.findAllByOrderByCustmNameAsc();
        return ResponseEntity.ok(ApiResponse.success(customers));
    }
}
