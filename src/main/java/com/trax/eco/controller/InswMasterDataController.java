package com.trax.eco.controller;

import com.trax.eco.service.InswPushService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/master-data")

public class InswMasterDataController {

    @Autowired
    private InswPushService pushService;

    @GetMapping("/{category}")
    public ResponseEntity<?> getMasterData(@PathVariable("category") String category) {
        return ResponseEntity.ok(Map.of("success", true, "data", pushService.getMasterData(category)));
    }

    @PostMapping
    public ResponseEntity<?> createMasterData(@RequestBody Map<String, Object> body) {
        String category = (String) body.get("category");
        String code = (String) body.get("code");
        String name = (String) body.get("name");
        String description = (String) body.get("description");
        Map<String, Object> result = pushService.createMasterData(category, code, name, description);
        if (result != null) {
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        }
        return ResponseEntity.ok(Map.of("success", false, "message", "Failed to create"));
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateMasterData(@PathVariable("id") int id, @RequestBody Map<String, Object> body) {
        boolean ok = pushService.updateMasterData(id, body);
        return ResponseEntity.ok(Map.of("success", ok, "data", ok ? "Updated" : "Failed"));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteMasterData(@PathVariable("id") int id) {
        boolean ok = pushService.deleteMasterData(id);
        return ResponseEntity.ok(Map.of("success", ok, "data", ok ? "Deleted" : "Failed"));
    }
}
