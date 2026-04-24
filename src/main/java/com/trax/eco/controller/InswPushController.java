package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/insw")

public class InswPushController {

    @Autowired
    private InswPushService pushService;

    /**
     * POST /api/insw/save-log — Save push log entry (called by frontend after INSW push)
     */
    @SuppressWarnings("unchecked")
    @PostMapping("/save-log")
    public ResponseEntity<?> savePushLog(@RequestBody Map<String, Object> body,
                                          @RequestParam("username") String username) {
        int fileId = ((Number) body.get("fileId")).intValue();
        String status = (String) body.get("status");
        int httpStatus = body.get("httpStatus") != null ? ((Number) body.get("httpStatus")).intValue() : 0;
        String requestBody = (String) body.get("requestBody");
        String responseBody = (String) body.get("responseBody");
        String errorMessage = (String) body.get("errorMessage");
        int duration = body.get("duration") != null ? ((Number) body.get("duration")).intValue() : 0;

        Map<String, Object> result = pushService.savePushLog(fileId, status, httpStatus, requestBody, responseBody, errorMessage, duration, username);
        if (result != null) {
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        }
        return ResponseEntity.ok(Map.of("success", false, "message", "Failed to save log"));
    }

    /**
     * GET /api/insw/push-log — Get push history
     */
    @GetMapping("/push-log")
    public ResponseEntity<?> getPushHistory() {
        return ResponseEntity.ok(Map.of("success", true, "data", pushService.getPushHistory()));
    }

    /**
     * GET /api/insw/config — Get INSW API configuration
     */
    @GetMapping("/config")
    public ResponseEntity<?> getApiConfig() {
        return ResponseEntity.ok(Map.of("success", true, "data", pushService.getApiConfig()));
    }

    /**
     * PUT /api/insw/config — Update INSW API configuration
     */
    @SuppressWarnings("unchecked")
    @PutMapping("/config")
    public ResponseEntity<?> updateApiConfig(@RequestBody Map<String, String> updates,
                                               @RequestParam("username") String username) {
        boolean ok = pushService.updateApiConfig(updates, username);
        return ResponseEntity.ok(Map.of("success", ok, "data", ok ? "Updated" : "Failed"));
    }
}
