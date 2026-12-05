package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.AccessoryWHService;
import com.trax.eco.service.AccessoryWHService.ResourceNotFoundException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accessory-wh")
public class AccessoryWHController {

    @Autowired
    private AccessoryWHService accessoryWHService;

    private String getCurrentEmployee() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl user) {
            return user.getUsername() != null ? user.getUsername() : "WEB";
        }
        return auth != null && auth.getName() != null ? auth.getName() : "WEB";
    }

    private String getCurrentFactory() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl user) {
            return user.getFactory() != null ? user.getFactory() : "";
        }
        return "";
    }

    /**
     * GET /api/accessory-wh/check-result?itemNumber=xxx&color=xxx&batchNumber=xxx
     */
    @GetMapping("/check-result")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> checkResult(
            @RequestParam(required = false) String itemNumber,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String batchNumber) {
        try {
            Map<String, Object> result = accessoryWHService.checkResult(itemNumber, color, batchNumber);
            return ResponseEntity.ok(ApiResponse.success(List.of(result)));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * GET /api/accessory-wh/search
     * Search New ERP [172.17.70.131] (A1A / TAN) with live shelf enrichment.
     */
    @GetMapping("/search")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> searchItems(
            @RequestParam(required = false, defaultValue = "ALL") String company,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String size,
            @RequestParam(required = false) String style,
            @RequestParam(required = false) String config,
            @RequestParam(required = false) String warehouse,
            @RequestParam(required = false) String location,
            @RequestParam(required = false, defaultValue = "true") boolean onlyAccessory) {
        try {
            List<Map<String, Object>> rows = accessoryWHService.searchItems(
                    company, keyword, item, po, color, size, style, config, warehouse, location, onlyAccessory);
            return ResponseEntity.ok(ApiResponse.success(rows));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * GET /api/accessory-wh/barcode/{barCode}
     * Instant QR lookup for Scan Putaway & Scan Issue screens.
     */
    @GetMapping("/barcode/{barCode}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getByBarCode(@PathVariable String barCode) {
        try {
            Map<String, Object> pkg = accessoryWHService.getByBarCode(barCode);
            return ResponseEntity.ok(ApiResponse.success(pkg));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(404, ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * GET /api/accessory-wh/packages
     * Shelf Inventory & Location Lookup (Tồn kệ & Vị trí / Reprint / FIFO Pick Helper).
     */
    @GetMapping("/packages")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getPackages(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String location,
            @RequestParam(required = false) String barCode,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String color,
            @RequestParam(required = false) String size,
            @RequestParam(required = false) String style,
            @RequestParam(required = false) String config,
            @RequestParam(required = false) String warehouse,
            @RequestParam(required = false) String factory,
            @RequestParam(required = false, defaultValue = "ALL") String status,
            @RequestParam(required = false, defaultValue = "false") boolean exactMatch,
            @RequestParam(required = false, defaultValue = "false") boolean includeEmpty,
            @RequestParam(required = false, defaultValue = "FIFO") String sort,
            @RequestParam(required = false, defaultValue = "300") int limit) {
        try {
            Map<String, Object> res = accessoryWHService.getPackages(
                    keyword, location, barCode, item, po, color, size, style, config, warehouse, factory, status, exactMatch, includeEmpty, sort, limit);
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/print (and /print-labels)
     * Single or Split-Package 2D QR creation with atomic 15-digit numeric codes.
     */
    @PostMapping({"/print", "/print-labels"})
    public ResponseEntity<ApiResponse<Map<String, Object>>> printLabels(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.createPrintLabels(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/putaway
     * Single or Batch Scan Putaway / Shelf Transfer.
     */
    @PostMapping("/putaway")
    public ResponseEntity<ApiResponse<Map<String, Object>>> putaway(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.putawayByBarCodes(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(404, ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/putaway-manual
     */
    @PostMapping("/putaway-manual")
    public ResponseEntity<ApiResponse<Map<String, Object>>> putawayManual(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.putawayManual(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/putaway-manual-bulk
     */
    @PostMapping("/putaway-manual-bulk")
    public ResponseEntity<ApiResponse<Map<String, Object>>> putawayManualBulk(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.putawayManualBulk(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/issue
     * Issue / Pick & Deduct Accessory QR packages to Job / Sewing Line.
     */
    @PostMapping("/issue")
    public ResponseEntity<ApiResponse<Map<String, Object>>> issuePackages(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.issuePackages(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(404, ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * GET /api/accessory-wh/issues
     * Issue History query with filters.
     */
    @GetMapping("/issues")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getIssueHistory(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String dateFrom,
            @RequestParam(required = false) String dateTo,
            @RequestParam(required = false) String job,
            @RequestParam(required = false) String item,
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String facLine,
            @RequestParam(required = false) String factory,
            @RequestParam(required = false) String barCode,
            @RequestParam(required = false, defaultValue = "300") int limit) {
        try {
            Map<String, Object> res = accessoryWHService.getIssueHistory(
                    keyword, dateFrom, dateTo, job, item, po, facLine, factory, barCode, limit);
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/unassign-manual
     * Clear shelf location directly for an ERP line (without requiring QR codes).
     */
    @PostMapping("/unassign-manual")
    public ResponseEntity<ApiResponse<Map<String, Object>>> unassignManual(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.unassignManualByErpLine(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/unassign-shelf
     * Return 1 or multiple QR packages from shelf back to unlocated floor state.
     */
    @PostMapping("/unassign-shelf")
    public ResponseEntity<ApiResponse<Map<String, Object>>> unassignShelf(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.unassignShelfByBarCodes(payload, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(404, ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * DELETE /api/accessory-wh/barcode/{barCode}
     * Safely void / delete an unissued mistaken QR package.
     */
    @DeleteMapping("/barcode/{barCode}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteBarCode(@PathVariable String barCode) {
        try {
            Map<String, Object> res = accessoryWHService.deleteMistakenBarCode(barCode, getCurrentEmployee(), getCurrentFactory());
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (ResourceNotFoundException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(ApiResponse.error(404, ex.getMessage()));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * GET /api/accessory-wh/location-history?barCode=xxx
     */
    @GetMapping("/location-history")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getLocationHistory(@RequestParam String barCode) {
        try {
            List<Map<String, Object>> list = accessoryWHService.getLocationHistory(barCode);
            return ResponseEntity.ok(ApiResponse.success(list));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * POST /api/accessory-wh/print-zpl
     * Direct TCP Port 9100 Zebra LAN printing from Backend.
     */
    @PostMapping("/print-zpl")
    public ResponseEntity<ApiResponse<Map<String, Object>>> printZpl(@RequestBody Map<String, Object> payload) {
        try {
            Map<String, Object> res = accessoryWHService.printZplNetwork(payload);
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }

    /**
     * GET /api/accessory-wh/job-readiness
     * Live ERP Job BOM Auto-Pivot, Consumption Calculator (for N requested garments, e.g. 100 pcs)
     * & Warehouse Readiness Check (ERP On-Hand + QR Shelf Stock + Issued History).
     */
    @GetMapping("/job-readiness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getJobReadiness(
            @RequestParam(required = false) String job,
            @RequestParam(required = false) String selectedJob,
            @RequestParam(required = false, defaultValue = "ALL") String company,
            @RequestParam(required = false, defaultValue = "100") double reqQty,
            @RequestParam(required = false) String poFilter,
            @RequestParam(required = false) String fgColorFilter,
            @RequestParam(required = false, defaultValue = "true") boolean onlyAccessory) {
        try {
            Map<String, Object> res = accessoryWHService.getJobReadiness(
                    job, selectedJob, company, reqQty, poFilter, fgColorFilter, onlyAccessory);
            return ResponseEntity.ok(ApiResponse.success(res));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, ex.getMessage()));
        } catch (Exception ex) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(ApiResponse.error(500, ex.getMessage()));
        }
    }
}
