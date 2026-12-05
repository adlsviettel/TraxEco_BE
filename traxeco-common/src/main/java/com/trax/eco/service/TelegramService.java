package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.HashMap;
import java.util.Map;

@Service
public class TelegramService {

    private static final Logger logger = LoggerFactory.getLogger(TelegramService.class);

    @Value("${telegram.proxy-url:https://script.google.com/macros/s/AKfycbzcSyUQuxwxh6Vl50agelBhkwBXWC7DbIJrlxgsY0KMdeR9U6QGPdOINlI7l6usCMRHsQ/exec}")
    private String proxyUrl;

    @Value("${telegram.bot-token:8876506476:AAFPEJs9vU0Zu3Z94AH_16-_LazbMsa48tw}")
    private String botToken;

    @Value("${telegram.chat-id:6432191273}")
    private String chatId;

    @Value("${telegram.enabled:true}")
    private boolean enabled;

    private final RestTemplate restTemplate = new RestTemplate();

    @Async
    public void sendNotification(String text) {
        sendNotification(text, "HTML");
    }

    @Async
    public void sendNotification(String text, String parseMode) {
        if (!enabled) {
            logger.info("Telegram notification is disabled.");
            return;
        }

        try {
            boolean success = false;

            // 1. Try sending via Google Apps Script Proxy URL first (for environments where api.telegram.org is blocked)
            if (proxyUrl != null && !proxyUrl.trim().isEmpty()) {
                try {
                    HttpHeaders headers = new HttpHeaders();
                    headers.setContentType(MediaType.APPLICATION_JSON);

                    Map<String, Object> proxyPayload = new HashMap<>();
                    proxyPayload.put("token", botToken);
                    proxyPayload.put("bot_token", botToken);
                    proxyPayload.put("chat_id", chatId);
                    proxyPayload.put("text", text);
                    proxyPayload.put("parse_mode", parseMode != null ? parseMode : "HTML");
                    proxyPayload.put("parseMode", parseMode != null ? parseMode : "HTML");

                    HttpEntity<Map<String, Object>> entity = new HttpEntity<>(proxyPayload, headers);
                    ResponseEntity<String> response = restTemplate.postForEntity(proxyUrl, entity, String.class);

                    if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null && !response.getBody().contains("Exception:")) {
                        logger.info("Successfully sent Telegram notification via Proxy.");
                        success = true;
                    } else {
                        logger.warn("Proxy notification returned error body: {}", response.getBody());
                    }
                } catch (Exception pe) {
                    logger.warn("Proxy notification failed, trying direct Telegram API fallback: {}", pe.getMessage());
                }
            }

            // 2. Direct Telegram API fallback (if direct connection is allowed)
            if (!success && botToken != null && !botToken.trim().isEmpty()) {
                try {
                    String directUrl = "https://api.telegram.org/bot" + botToken + "/sendMessage";

                    HttpHeaders headers = new HttpHeaders();
                    headers.setContentType(MediaType.APPLICATION_JSON);

                    Map<String, Object> directPayload = new HashMap<>();
                    directPayload.put("chat_id", chatId);
                    directPayload.put("text", text);
                    directPayload.put("parse_mode", parseMode != null ? parseMode : "HTML");

                    HttpEntity<Map<String, Object>> entity = new HttpEntity<>(directPayload, headers);
                    ResponseEntity<String> response = restTemplate.postForEntity(directUrl, entity, String.class);

                    if (response.getStatusCode().is2xxSuccessful() && response.getBody() != null && response.getBody().contains("\"ok\":true")) {
                        logger.info("Successfully sent Telegram notification directly.");
                        success = true;
                    } else {
                        logger.error("Direct Telegram response not OK: {}", response.getBody());
                    }
                } catch (Exception de) {
                    logger.error("Direct Telegram notification failed: {}", de.getMessage());
                }
            }
        } catch (Exception e) {
            logger.error("Failed to send Telegram notification: {}", e.getMessage(), e);
        }
    }
}
