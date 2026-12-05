package com.trax.eco.kardex.controller;

import com.trax.eco.kardex.config.KardexOpenApiConfig;
import com.trax.eco.kardex.dto.KardexInventoryRequest;
import com.trax.eco.kardex.dto.KardexSearchRequest;
import com.trax.eco.kardex.service.KardexReportService;
import com.trax.eco.payload.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/kardex")
@Tag(name = "Kardex PowerPick Report API", description = "Overview reports (Inbound, Pick, Inventory) from PowerPick DB via Linked Server 192.168.1.248")
@SecurityRequirement(name = KardexOpenApiConfig.API_KEY_SCHEME)
public class KardexController {

    private static final String DATE_RANGE_EXAMPLE = """
            {
              "factoryCode": "A1AF1",
              "machineCode": "",
              "fromDate": "2026-11-10",
              "toDate": "2026-11-15",
              "searchText": "",
              "pageIndex": 0,
              "pageSize": 10
            }""";

    private static final String INVENTORY_EXAMPLE = """
            {
              "factoryCode": "A1AF2",
              "machineCode": "",
              "searchText": "",
              "pageIndex": 0,
              "pageSize": 10
            }""";

    private final KardexReportService reportService;

    @Value("${app.api-key.qcfb:trax_sec_qc_9f82a1bc34e8d2e1}")
    private String expectedApiKey;

    public KardexController(KardexReportService reportService) {
        this.reportService = reportService;
    }

    @PostMapping("/inbound")
    @Operation(
            summary = "Kardex Inbound Overview",
            description = "Calls [192.168.1.248].[PowerPick].[kar].[usp_Report_Overview_Inbound] (@pJSONDataSearch: FactoryCode, MachineCode, FromDate, ToDate)",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = false,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = KardexSearchRequest.class),
                            examples = @ExampleObject(name = "Default (có sẵn dữ liệu)", value = DATE_RANGE_EXAMPLE)
                    )
            )
    )
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getInbound(
            HttpServletRequest request,
            @RequestBody(required = false) KardexSearchRequest body) {

        if (!isAuthorized(request)) {
            return unauthorized();
        }
        return execute(() -> reportService.getInboundOverview(body));
    }

    @PostMapping("/pick")
    @Operation(
            summary = "Kardex Pick Overview",
            description = "Calls [192.168.1.248].[PowerPick].[kar].[usp_Report_Overview_Pick] (@pJSONDataSearch: FactoryCode, MachineCode, FromDate, ToDate)",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = false,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = KardexSearchRequest.class),
                            examples = @ExampleObject(name = "Default (có sẵn dữ liệu)", value = DATE_RANGE_EXAMPLE)
                    )
            )
    )
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getPick(
            HttpServletRequest request,
            @RequestBody(required = false) KardexSearchRequest body) {

        if (!isAuthorized(request)) {
            return unauthorized();
        }
        return execute(() -> reportService.getPickOverview(body));
    }

    @PostMapping("/inventory")
    @Operation(
            summary = "Kardex Inventory Overview",
            description = "Calls [192.168.1.248].[PowerPick].[kar].[usp_Report_Overview_Inventory] (@pJSONDataSearch: FactoryCode, MachineCode)",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = false,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = KardexInventoryRequest.class),
                            examples = @ExampleObject(name = "Default (có sẵn dữ liệu)", value = INVENTORY_EXAMPLE)
                    )
            )
    )
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getInventory(
            HttpServletRequest request,
            @RequestBody(required = false) KardexInventoryRequest body) {

        if (!isAuthorized(request)) {
            return unauthorized();
        }
        return execute(() -> reportService.getInventoryOverview(body));
    }

    @FunctionalInterface
    private interface ReportSupplier {
        List<Map<String, Object>> get();
    }

    private ResponseEntity<ApiResponse<List<Map<String, Object>>>> execute(ReportSupplier supplier) {
        try {
            List<Map<String, Object>> data = supplier.get();
            return ResponseEntity.ok(ApiResponse.success("success", data));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                    .body(ApiResponse.error(400, e.getMessage()));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(ApiResponse.error(500, e.getMessage()));
        }
    }

    private boolean isAuthorized(HttpServletRequest request) {
        if (expectedApiKey == null || expectedApiKey.isBlank()) {
            return false;
        }
        String provided = request.getHeader("X-API-KEY");
        if (provided == null || provided.trim().isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                provided.trim().getBytes(StandardCharsets.UTF_8),
                expectedApiKey.trim().getBytes(StandardCharsets.UTF_8)
        );
    }

    private ResponseEntity<ApiResponse<List<Map<String, Object>>>> unauthorized() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiResponse.error(401, "Unauthorized: Invalid or missing X-API-KEY"));
    }
}
