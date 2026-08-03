package com.trax.eco.rdml.controller;

import com.trax.eco.rdml.dto.ItemDto;
import com.trax.eco.rdml.dto.ScanOutRequest;
import com.trax.eco.rdml.dto.AiExtractResult;
import com.trax.eco.rdml.service.ItemService;
import com.trax.eco.rdml.service.AiStickerService;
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
    private final AiStickerService aiStickerService;

    // GET /api/rd-items?itemType=FABRIC&keyword=&category=&supplierName=&origin=&location=&page=0&size=20
    @GetMapping
    public ResponseEntity<Page<ItemDto>> list(
            @RequestParam(value = "itemType", required = false) String itemType,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "itemCode", required = false) String itemCode,
            @RequestParam(value = "category", required = false) String category,
            @RequestParam(value = "supplierName", required = false) String supplierName,
            @RequestParam(value = "color", required = false) String color,
            @RequestParam(value = "origin", required = false) String origin,
            @RequestParam(value = "location", required = false) String location,
            @RequestParam(value = "holder", required = false) String holder,
            @RequestParam(value = "parentId", required = false) Long parentId,
            @RequestParam(value = "garmentCategory", required = false) String garmentCategory,
            @RequestParam(value = "sportCategory", required = false) String sportCategory,
            @RequestParam(value = "styleNo", required = false) String styleNo,
            @RequestParam(value = "sampleStage", required = false) String sampleStage,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        return ResponseEntity.ok(itemService.search(itemType, keyword, itemCode, category, supplierName, color, origin, location, holder, parentId, garmentCategory, sportCategory, styleNo, sampleStage, page, size));
    }

    // GET /api/items/{id}
    @GetMapping("/{id}")
    public ResponseEntity<ItemDto> getById(@PathVariable Long id) {
        return ResponseEntity.ok(itemService.getById(id));
    }

    // GET /api/rd-items/{id}/children
    @GetMapping("/{id}/children")
    public ResponseEntity<List<ItemDto>> getChildren(@PathVariable Long id) {
        return ResponseEntity.ok(itemService.getChildren(id));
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

    // POST /api/items/{id}/scan-in
    @PostMapping("/{id}/scan-in")
    public ResponseEntity<Void> scanIn(@PathVariable Long id, @RequestBody ScanOutRequest req) {
        itemService.scanIn(id, req);
        return ResponseEntity.ok().build();
    }

    // GET /api/rd-items/{id}/scan-logs
    @GetMapping("/{id}/scan-logs")
    public ResponseEntity<List<com.trax.eco.rdml.dto.ScanLogDto>> scanLogs(@PathVariable Long id) {
        return ResponseEntity.ok(itemService.getScanLogs(id));
    }

    // GET /api/rd-items/history/recent
    @GetMapping("/history/recent")
    public ResponseEntity<List<com.trax.eco.rdml.dto.ScanLogDto>> recentScanLogs() {
        return ResponseEntity.ok(itemService.getRecentScanLogs());
    }

    // GET /api/rd-items/history
    @GetMapping("/history")
    public ResponseEntity<Page<com.trax.eco.rdml.dto.ScanLogDto>> searchScanLogs(
            @RequestParam(value = "startDate", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime startDate,
            @RequestParam(value = "endDate", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE_TIME) java.time.LocalDateTime endDate,
            @RequestParam(value = "itemType", required = false) String itemType,
            @RequestParam(value = "actionType", required = false) String actionType,
            @RequestParam(value = "keyword", required = false) String keyword,
            @RequestParam(value = "page", defaultValue = "0") int page,
            @RequestParam(value = "size", defaultValue = "20") int size
    ) {
        org.springframework.data.domain.Pageable pageable = org.springframework.data.domain.PageRequest.of(page, size);
        return ResponseEntity.ok(itemService.searchScanLogs(startDate, endDate, itemType, actionType, keyword, pageable));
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

    // POST /api/rd-items/extract-sticker
    @PostMapping("/extract-sticker")
    public ResponseEntity<AiExtractResult> extractSticker(
            @RequestParam("file") MultipartFile file,
            @RequestParam("itemType") String itemType) {
        return ResponseEntity.ok(aiStickerService.extractSticker(file, itemType));
    }

    // GET /api/rd-items/images/{filename}
    @GetMapping(value = "/images/{filename:.+}", produces = {MediaType.IMAGE_JPEG_VALUE, MediaType.IMAGE_PNG_VALUE})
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

    // GET /api/rd-items/options?field={field}
    @GetMapping("/options")
    public ResponseEntity<List<String>> getOptions(@RequestParam("field") String field) {
        return ResponseEntity.ok(itemService.getOptions(field));
    }

    // GET /api/rd-items/check-duplicate?itemCode={itemCode}&itemType={itemType}&excludeId={excludeId}
    @GetMapping("/check-duplicate")
    public ResponseEntity<Boolean> checkDuplicate(
            @RequestParam("itemCode") String itemCode,
            @RequestParam("itemType") String itemType,
            @RequestParam(value = "excludeId", required = false) Long excludeId) {
        return ResponseEntity.ok(itemService.checkDuplicateCode(itemCode, itemType, excludeId));
    }

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ItemController.class);

    // Global error handler
    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> handleError(RuntimeException e) {
        log.error("Unhandled exception in ItemController", e);
        return ResponseEntity.badRequest().body(Map.of("error", e.getMessage() != null ? e.getMessage() : "Unknown error"));
    }
}

