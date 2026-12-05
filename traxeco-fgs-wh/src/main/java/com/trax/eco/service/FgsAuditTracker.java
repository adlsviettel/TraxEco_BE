package com.trax.eco.service;

import com.trax.eco.security.services.UserDetailsImpl;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
public class FgsAuditTracker {

    private static final String MODULE = "FGS_WH";

    @Autowired
    private ActivityTrackingService activityTrackingService;

    public String getCurrentUsername(String fallback) {
        try {
            Authentication auth = SecurityContextHolder.getContext().getAuthentication();
            if (auth != null && auth.getPrincipal() instanceof UserDetailsImpl user) {
                return user.getUsername();
            }
            if (auth != null && auth.getName() != null && !"anonymousUser".equalsIgnoreCase(auth.getName())) {
                return auth.getName();
            }
        } catch (Exception ignored) {
        }
        return (fallback != null && !fallback.isBlank()) ? fallback : "unknown";
    }

    public void log(String action, String details) {
        log(null, action, details);
    }

    public void log(String explicitUsername, String action, String details) {
        try {
            String username = getCurrentUsername(explicitUsername);
            String ip = "";
            String ua = "";
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs instanceof ServletRequestAttributes sra) {
                HttpServletRequest req = sra.getRequest();
                String xff = req.getHeader("X-Forwarded-For");
                ip = (xff != null && !xff.isBlank()) ? xff.split(",")[0].trim() : req.getRemoteAddr();
                ua = req.getHeader("User-Agent");
            }
            activityTrackingService.logActivity(username, action, MODULE, details, ip, ua);
        } catch (Exception ignored) {
        }
    }
}