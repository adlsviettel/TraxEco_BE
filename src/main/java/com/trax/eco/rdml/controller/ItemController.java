package com.trax.eco.rdml.controller;

import com.trax.eco.rdml.dto.ItemDto;
import com.trax.eco.rdml.dto.ScanOutRequest;
import com.trax.eco.rdml.entity.ItemScanLog;
import com.trax.eco.rdml.service.ItemService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/rd-items")
@RequiredArgsConstructor
public class ItemController {

    private final ItemService itemService;

    // GET /api/rd-items?itemType=FABRIC&keyword=&category=&supplierName=&origin=&location=&holder=&page=0&size=20
    @GetMapping
    public ResponseEntity<Page<ItemDto>> list(
            @RequestParam(value = "itemType", required = false) String itemType,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "supplierName", required = false) String supplierName,
            @RequestParam(value = "origin", required = false) String origin,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "holder", required = false) String holder,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(itemService.search(itemType, keyword, category, supplierName, origin, location, holder, page, size));
    }

    // GET /api/items/{id}
    @GetMapping("/{id}")
    public ResponseEntity<ItemDto> getById(@PathVariable Long id) {
        return ResponseEntity.ok(itemService.getById(id));
    }

    // GET /api/items/qr/{qrCode}
    @GetMapping("/qr/{qrCode}")
    public ResponseEntity<ItemDto> getByQr(@PathVariable String qrCode) {
        return ResponseEntity.ok(itemService.getByQrCode(qrCode));
    }

    // POST /api/items
    @PostMapping
    public ResponseEntity<ItemDto> create(@RequestBody ItemDto dto) {
        return ResponseEntity.ok(itemService.create(dto));
    }

    // PUT /api/items/{id}
    @PutMapping("/{id}")
    public ResponseEntity<ItemDto> update(@PathVariable Long id, @RequestBody ItemDto dto) {
        return ResponseEntity.ok(itemService.update(id, dto));
    }

    // DELETE /api/items/{id}  (soft delete)
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        itemService.softDelete(id);
        return ResponseEntity.noContent().build();
    }

    // POST /api/items/{id}/scan-out
    @PostMapping("/{id}/scan-out")
    public ResponseEntity<Void> scanOut(@PathVariable Long id, @RequestBody ScanOutRequest req) {
        itemService.scanOut(id, req);
        return ResponseEntity.ok().build();
    }

    // GET /api/items/{id}/scan-logs
    @GetMapping("/{id}/scan-logs")
    public ResponseEntity<List<ItemScanLog>> scanLogs(@PathVariable Long id) {
        return ResponseEntity.ok(itemService.getScanLogs(id));
    }

    // POST /api/items/upload-image
    @PostMapping("/upload-image")
    public ResponseEntity<?> uploadImage(@RequestParam("file") MultipartFile file) {
        try {
            Map<String, Object> result = itemService.uploadImage(file);
            return ResponseEntity.ok(result.get("url")); // return raw string URL for frontend rdMaterialApi
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("Image upload failed: " + e.getMessage());
        }
    }

    // GET /api/items/images/{filename}
    @GetMapping(value = "/images/{filename}", produces = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE})
    public ResponseEntity<byte[]> serveImage(@PathVariable String filename) {
        try {
            byte[] imageBytes = itemService.getImageBytes(filename);
            HttpHeaders headers = new HttpHeaders();
            headers.setCacheControl("max-age=31536000, public");
            return new ResponseEntity<>(imageBytes, headers, HttpStatus.OK);
        } catch (Exception e) {
            return new ResponseEntity<>(HttpStatus.NOT_FOUND);
        }
    }

    // Global error handler
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> handleError(RuntimeException e) {
        try {
            java.nio.file.Files.writeString(
                java.nio.file.Paths.get("logs/my_error.txt"), 
                e.getClass().getName() + ": " + e.getMessage() + "\n" + java.util.Arrays.toString(e.getStackTrace()),
                java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.TRUNCATE_EXISTING
            );
        } catch (Exception ex) {
            // ignore
        }
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() != null ? e.getMessage() : "Unknown error"));
    }
}

