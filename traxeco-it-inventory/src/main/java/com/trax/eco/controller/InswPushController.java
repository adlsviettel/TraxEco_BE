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

    /**
     * POST /api/insw/proxy/transaksi — Proxy push to INSW API to avoid CORS
     */
    @PostMapping("/proxy/transaksi")
    public ResponseEntity<?> proxyPushToInsw(
            @RequestHeader("x-inswkey") String inswKey,
            @RequestHeader("x-unique-key") String uniqueKey,
            @RequestBody Object body) {
        try {
            String apiUrl = "https://api.insw.go.id/api-prod/inventory/temp/transaksi";
            Map<String, String> config = pushService.getApiConfig();
            if (config != null && config.containsKey("api-url") && config.get("api-url") != null && !config.get("api-url").trim().isEmpty()) {
                apiUrl = config.get("api-url").trim();
            }

            // Force TLS 1.2 to bypass global TLS 1.0 constraint for SQL Server 2008
            javax.net.ssl.SSLContext sslContext = javax.net.ssl.SSLContext.getInstance("TLSv1.2");
            sslContext.init(null, null, new java.security.SecureRandom());
            
            org.apache.hc.client5.http.ssl.SSLConnectionSocketFactory sslSocketFactory = 
                org.apache.hc.client5.http.ssl.SSLConnectionSocketFactoryBuilder.create()
                    .setSslContext(sslContext)
                    .build();
                    
            org.apache.hc.client5.http.io.HttpClientConnectionManager cm = 
                org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder.create()
                    .setSSLSocketFactory(sslSocketFactory)
                    .build();
                    
            org.apache.hc.client5.http.impl.classic.CloseableHttpClient httpClient = 
                org.apache.hc.client5.http.impl.classic.HttpClients.custom()
                    .setConnectionManager(cm)
                    .build();
                    
            org.springframework.http.client.HttpComponentsClientHttpRequestFactory requestFactory = 
                new org.springframework.http.client.HttpComponentsClientHttpRequestFactory(httpClient);
                
            org.springframework.web.client.RestTemplate restTemplate = new org.springframework.web.client.RestTemplate(requestFactory);

            org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
            headers.setContentType(org.springframework.http.MediaType.APPLICATION_JSON);
            headers.set("x-insw-key", inswKey);
            headers.set("x-unique-key", uniqueKey);
            org.springframework.http.HttpEntity<Object> requestEntity = new org.springframework.http.HttpEntity<>(body, headers);
            
            org.springframework.http.ResponseEntity<Object> response = restTemplate.exchange(
                    apiUrl,
                    org.springframework.http.HttpMethod.POST,
                    requestEntity,
                    Object.class
            );
            return ResponseEntity.status(response.getStatusCode()).body(response.getBody());
        } catch (org.springframework.web.client.HttpStatusCodeException e) {
            return ResponseEntity.status(e.getStatusCode()).body(e.getResponseBodyAsString());
        } catch (Exception e) {
            return ResponseEntity.status(500).body(Map.of("message", e.getMessage()));
        }
    }
}
