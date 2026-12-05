package com.trax.eco.controller;

import com.trax.eco.service.TelegramService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/telegram")
public class TelegramController {

    @Autowired
    private TelegramService telegramService;

    @PostMapping("/send")
    public ResponseEntity<?> sendTelegramNotification(@RequestBody Map<String, String> payload) {
        String message = payload.get("message");
        if (message == null || message.trim().isEmpty()) {
            message = "<b>[TRAX-ECO Alert]</b>\nTest notification from TraxEco System!";
        }
        telegramService.sendNotification(message);
        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("message", "Telegram notification triggered.");
        return ResponseEntity.ok(res);
    }

    @GetMapping("/test")
    public ResponseEntity<?> testTelegram() {
        String message = "🚀 <b>[TRAX-ECO R&D Material System]</b>\n\nNotification Test Connection Successful!\n⏰ <i>Time: " + new java.util.Date() + "</i>";
        telegramService.sendNotification(message);
        Map<String, Object> res = new HashMap<>();
        res.put("success", true);
        res.put("message", "Test Telegram notification sent!");
        return ResponseEntity.ok(res);
    }
}
