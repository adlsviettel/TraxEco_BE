package com.trax.eco.controller;

import com.trax.eco.dto.totaltv.LineDetailDTO;
import com.trax.eco.dto.totaltv.TotalTvDashboardDTO;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.service.TotalTvService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/total-tv")
@CrossOrigin(origins = "*", maxAge = 3600)
public class TotalTvController {

    @Autowired
    private TotalTvService totalTvService;

    @GetMapping("/factories")
    public ResponseEntity<ApiResponse<List<String>>> getAvailableFactories() {
        List<String> factories = totalTvService.getAvailableFactories();
        return ResponseEntity.ok(ApiResponse.success(factories));
    }

    @GetMapping
    public ResponseEntity<ApiResponse<TotalTvDashboardDTO>> getTotalTvData(
            @RequestParam(value = "factory", required = false, defaultValue = "F3") String factory,
            @RequestParam(value = "date", required = false) String date) {
        TotalTvDashboardDTO data = totalTvService.getTotalTvDashboardData(factory, date);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/line-detail")
    public ResponseEntity<ApiResponse<LineDetailDTO>> getLineDetail(
            @RequestParam("line") String line,
            @RequestParam(value = "date", required = false) String date) {
        LineDetailDTO detail = totalTvService.getLineDetail(line, date);
        return ResponseEntity.ok(ApiResponse.success(detail));
    }
}
