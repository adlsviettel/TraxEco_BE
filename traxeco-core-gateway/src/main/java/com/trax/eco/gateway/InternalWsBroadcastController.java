package com.trax.eco.gateway;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.web.bind.annotation.*;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/internal")
public class InternalWsBroadcastController {

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    /**
     * Receives STOMP topic broadcasts forwarded from child services (8201..8209)
     * and relays them to WebSocket clients connected to Port 8200.
     */
    @PostMapping("/ws-broadcast")
    public ResponseEntity<?> broadcastFromChildService(
            @RequestBody Map<String, String> body,
            HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (!"127.0.0.1".equals(remoteAddr) && !"0:0:0:0:0:0:0:1".equals(remoteAddr) && !"::1".equals(remoteAddr)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", "Localhost only"));
        }
        String destination = body != null ? body.get("destination") : null;
        String payload = body != null ? body.getOrDefault("payload", "") : "";
        if (destination != null && destination.startsWith("/topic/")) {
            messagingTemplate.convertAndSend(destination, payload);
        }
        return ResponseEntity.ok(Map.of("relayed", true));
    }

    /**
     * Health overview of all 10 modular backend services (8200..8209).
     */
    @GetMapping("/services-status")
    public ResponseEntity<?> getServicesStatus() {
        List<Map<String, Object>> services = new ArrayList<>();
        int[] ports = {8200, 8201, 8202, 8203, 8204, 8205, 8206, 8207, 8208, 8209, 8210};
        for (int port : ports) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("port", port);
            item.put("module", GatewayReverseProxyFilter.resolveModuleName(port));
            item.put("up", port == 8200 || isPortListening(port));
            services.add(item);
        }
        return ResponseEntity.ok(Map.of("gatewayPort", 8200, "services", services));
    }

    private boolean isPortListening(int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 250);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
