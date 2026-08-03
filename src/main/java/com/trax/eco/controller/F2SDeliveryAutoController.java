package com.trax.eco.controller;

import com.trax.eco.payload.AutoDeliveryDto.AutoDeliveryDataResponse;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.F2SDeliveryAutoService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/f2s-delivery/auto")
public class F2SDeliveryAutoController {

    @Autowired
    private F2SDeliveryAutoService autoService;

    @GetMapping("/search-po")
    public ResponseEntity<ApiResponse<List<String>>> searchPOs(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {
            
        List<String> listPO = autoService.searchPOs(facLine, poNo);
        return ResponseEntity.ok(ApiResponse.success(listPO));
    }

    @GetMapping("/data")
    public ResponseEntity<ApiResponse<AutoDeliveryDataResponse>> getAutoDeliveryData(
            @RequestParam String poNo,
            @RequestParam(defaultValue = "FGS") String facLine) {
            
        AutoDeliveryDataResponse data = autoService.getAutoDeliveryData(poNo, facLine);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/pack-types")
    public ResponseEntity<ApiResponse<List<com.trax.eco.payload.PackTypeDto>>> getPackTypes() {
        return ResponseEntity.ok(ApiResponse.success(autoService.getPackTypes()));
    }

    @GetMapping("/validate-crate")
    public ResponseEntity<ApiResponse<Boolean>> validateCrateBarcode(@RequestParam String barcode) {
        return ResponseEntity.ok(ApiResponse.success(autoService.validateCrateBarcode(barcode)));
    }

    @PostMapping("/save")
    public ResponseEntity<ApiResponse<Boolean>> savePackQueue(
            @RequestBody com.trax.eco.payload.AutoDeliveryDto.SavePackQueueRequest req,
            @CurrentUser UserDetailsImpl user) {
        
        req.setUsername(user.getUsername());
        boolean success = autoService.saveDeliveryData(req);
        
        if (success) {
            return ResponseEntity.ok(ApiResponse.success("Đã lưu và xử lý thành công!", true));
        } else {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "Xử lý thất bại."));
        }
    }
}
