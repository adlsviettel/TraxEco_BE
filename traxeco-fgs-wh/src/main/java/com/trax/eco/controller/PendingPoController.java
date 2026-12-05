package com.trax.eco.controller;

import com.trax.eco.dto.PendingPoOutputDTO;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.service.PendingPoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/pending-po")
@CrossOrigin(origins = "*", maxAge = 3600)
public class PendingPoController {

    @Autowired
    private PendingPoService pendingPoService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<PendingPoOutputDTO>>> getPendingPos(
            @RequestParam(value = "factory", required = false, defaultValue = "F3") String factory) {
        List<PendingPoOutputDTO> list = pendingPoService.getPendingPosByFactory(factory);
        return ResponseEntity.ok(ApiResponse.success(list));
    }

    @GetMapping("/factories")
    public ResponseEntity<ApiResponse<List<String>>> getAvailableFactories() {
        List<String> factories = pendingPoService.getAvailableFactories();
        return ResponseEntity.ok(ApiResponse.success(factories));
    }
}
