package com.trax.eco.controller;

import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.ActivityTrackingService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/tracking")
public class ActivityTrackingController {

    @Autowired
    private ActivityTrackingService trackingService;

    private String getUsername() {
        try {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl user) {
                return user.getUsername();
            }
        } catch (Exception ignored) {}
        return "anonymous";
    }

    private String getClientIp(HttpServletRequest request) {
        String xff = request.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) {
            return xff.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * POST /api/tracking/log
     * Body: { "action": "PAGE_VISIT", "module": "F2S_DELIVERY", "details": "/deliver" }
     */
    @PostMapping("/log")
    public ResponseEntity<?> logActivity(@RequestBody Map<String, String> payload, HttpServletRequest request) {
        String action = payload.getOrDefault("action", "UNKNOWN");
        String module = payload.get("module");
        String details = payload.get("details");
        String username = getUsername();
        String ip = getClientIp(request);
        String ua = request.getHeader("User-Agent");

        trackingService.logActivity(username, action, module, details, ip, ua);
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    /**
     * POST /api/tracking/heartbeat
     * Body: { "page": "/deliver" }
     */
    @PostMapping("/heartbeat")
    public ResponseEntity<?> heartbeat(@RequestBody Map<String, String> payload, HttpServletRequest request) {
        String username = getUsername();
        String page = payload.getOrDefault("page", "");
        String ip = getClientIp(request);

        trackingService.logActivity(username, "HEARTBEAT", null, page, ip, null);
        return ResponseEntity.ok(Map.of("status", "ok"));
    }

    /**
     * GET /api/tracking/activities?username=&action=&module=&fromDate=&toDate=&limit=200
     */
    @GetMapping("/activities")
    public ResponseEntity<?> getActivities(
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String module,
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate,
            @RequestParam(defaultValue = "200") int limit
    ) {
        return ResponseEntity.ok(trackingService.getActivities(username, action, module, fromDate, toDate, limit));
    }

    /**
     * GET /api/tracking/online-users
     */
    @GetMapping("/online-users")
    public ResponseEntity<?> getOnlineUsers() {
        return ResponseEntity.ok(trackingService.getOnlineUsers());
    }

    /**
     * GET /api/tracking/stats?fromDate=&toDate=
     */
    @GetMapping("/stats")
    public ResponseEntity<?> getStats(
            @RequestParam(required = false) String fromDate,
            @RequestParam(required = false) String toDate
    ) {
        return ResponseEntity.ok(trackingService.getStats(fromDate, toDate));
    }
}
