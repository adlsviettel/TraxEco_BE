package com.trax.eco.controller;

import com.trax.eco.entity.InswCategoryMapping;
import com.trax.eco.repository.InswCategoryMappingRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/insw/mappings")
@CrossOrigin(origins = "*", maxAge = 3600)
public class InswCategoryMappingController {

    @Autowired
    private InswCategoryMappingRepository repository;

    @GetMapping
    public List<InswCategoryMapping> getAll() {
        return repository.findAll();
    }

    @PostMapping
    public InswCategoryMapping createOrUpdate(@RequestBody InswCategoryMapping mapping) {
        return repository.save(mapping);
    }
    
    @DeleteMapping("/{id}")
    public void delete(@PathVariable("id") Long id) {
        repository.deleteById(id);
    }
}
