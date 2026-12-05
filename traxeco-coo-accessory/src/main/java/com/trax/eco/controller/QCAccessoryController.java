package com.trax.eco.controller;

import com.trax.eco.dto.qcaccessory.*;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.service.QCAccessoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/qc-accessory")
public class QCAccessoryController {

    @Autowired
    private QCAccessoryService qcAccessoryService;

    @PostMapping("/search-invoice")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> searchInvoice(@RequestBody SearchInvoiceRequest req) {
        List<Map<String, Object>> data = qcAccessoryService.searchInvoice(req.getInvoiceNumber());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @PostMapping("/pick-items")
    public ResponseEntity<ApiResponse<String>> pickItems(@RequestBody PickItemsRequest req) {
        qcAccessoryService.pickItems(req.getIds(), req.getUserName(), req.getFac());
        return ResponseEntity.ok(ApiResponse.success("Picked items successfully"));
    }

    @GetMapping("/aql-levels")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAQLLevels(@RequestParam(required = false) String customer) {
        List<Map<String, Object>> data = qcAccessoryService.getAQLLevels(customer);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/defect-codes")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getDefectCodes() {
        List<Map<String, Object>> data = qcAccessoryService.getDefectCodes();
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @PostMapping("/add-defect")
    public ResponseEntity<ApiResponse<String>> addDefect(@RequestBody AddDefectRequest req) {
        qcAccessoryService.addDefect(req.getIds(), req.getCode(), req.getQty(), req.getImage(), req.getCreatedBy());
        return ResponseEntity.ok(ApiResponse.success("Defect added successfully"));
    }

    @DeleteMapping("/remove-defect")
    public ResponseEntity<ApiResponse<String>> removeDefect(@RequestBody RemoveDefectRequest req) {
        qcAccessoryService.removeDefect(req.getId(), req.getCode());
        return ResponseEntity.ok(ApiResponse.success("Defect removed successfully"));
    }

    @PutMapping("/update-result")
    public ResponseEntity<ApiResponse<String>> updateResult(@RequestBody UpdateResultRequest req) {
        qcAccessoryService.updateResult(req.getIds(), req.getResult(), req.getRemark(), req.getMetal(), req.getUserName());
        return ResponseEntity.ok(ApiResponse.success("QC result updated successfully"));
    }

    @PutMapping("/update-humidity")
    public ResponseEntity<ApiResponse<String>> updateHumidity(@RequestBody UpdateHumidityRequest req) {
        qcAccessoryService.updateHumidity(req.getIds(), req.getHumidity());
        return ResponseEntity.ok(ApiResponse.success("Humidity updated successfully"));
    }

    @PostMapping("/approval")
    public ResponseEntity<ApiResponse<String>> approval(@RequestBody ApprovalRequest req) {
        qcAccessoryService.approval(req.getIds(), req.getStatus(), req.getUserName());
        return ResponseEntity.ok(ApiResponse.success("Approval status updated successfully"));
    }

    @PostMapping("/history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getHistory(@RequestBody HistorySearchRequest req) {
        List<Map<String, Object>> data = qcAccessoryService.getHistory(req.getFac(), req.getDateFrom(), req.getDateTo());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/defect-detail")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getDefectDetail(@RequestParam String id) {
        List<Map<String, Object>> data = qcAccessoryService.getDefectDetail(id);
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("/refresh-invoice")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> refreshInvoice() {
        List<Map<String, Object>> data = qcAccessoryService.refreshInvoice();
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @PutMapping("/delete-inspection")
    public ResponseEntity<ApiResponse<String>> deleteInspection(@RequestBody DeleteInspectionRequest req) {
        qcAccessoryService.deleteInspection(req.getIds(), req.getUserName());
        return ResponseEntity.ok(ApiResponse.success("Inspection soft-deleted successfully"));
    }

    @PostMapping("/upload-image")
    public ResponseEntity<ApiResponse<Map<String, String>>> uploadImage(@RequestParam("file") MultipartFile file) throws IOException {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "File is empty"));
        }
        String uploadDir = "C:/TraxEcoData/AccWHImageDF/";
        File dir = new File(uploadDir);
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String fileName = UUID.randomUUID().toString() + "_" + file.getOriginalFilename();
        Path filePath = Paths.get(uploadDir + fileName);
        Files.write(filePath, file.getBytes());

        return ResponseEntity.ok(ApiResponse.success(Map.of("fileName", fileName, "url", "/api/qc-accessory/images/" + fileName)));
    }
}
