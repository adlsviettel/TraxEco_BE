package com.trax.eco.controller;

import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.service.EmailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/auth/test-email")
public class TestEmailController {

    @Autowired
    private EmailService emailService;

    @GetMapping
    public ResponseEntity<ApiResponse<Object>> sendTestEmail(@RequestParam String to) {
        try {
            emailService.sendEmail(to, "Test Email from TraxEco", "This is a test email sent from the TraxEco application.");
            return ResponseEntity.ok(ApiResponse.success(Map.of("message", "Test email sent successfully to " + to)));
        } catch (Exception e) {
            return ResponseEntity.badRequest().body(ApiResponse.error(400, "Failed to send email: " + e.getMessage()));
        }
    }
}
