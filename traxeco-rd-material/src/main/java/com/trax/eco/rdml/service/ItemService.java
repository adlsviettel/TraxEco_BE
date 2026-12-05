package com.trax.eco.rdml.service;

import com.trax.eco.rdml.dto.ItemDto;
import com.trax.eco.rdml.dto.ScanOutRequest;
import com.trax.eco.rdml.entity.*;
import com.trax.eco.rdml.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.JpaRepository;

@Service
@RequiredArgsConstructor
public class ItemService {

    private final ItemRepository itemRepo;
    private final ItemFabricRepository fabricRepo;
    private final ItemAccessoryRepository accessoryRepo;
    private final ItemPatternRepository patternRepo;
    private final ItemProductRepository productRepo;
    private final ItemCatalogRepository catalogRepo;
    private final ItemScanLogRepository scanLogRepo;
    private final MasterItemRepository masterItemRepo;
    private final jakarta.persistence.EntityManager entityManager;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.trax.eco.service.TelegramService telegramService;

    private static final Logger logger = LoggerFactory.getLogger(ItemService.class);
    
    @org.springframework.beans.factory.annotation.Value("${app.upload.dir:\\\\192.168.1.248\\qc f1\\RDMaterialLib\\item_images}")
    private String uploadDir;

    private void sendTelegramAlert(String action, Item item, String detail) {
        if (telegramService == null || item == null) return;
        try {
            String type = item.getItemType() != null ? item.getItemType() : "ITEM";
            String code = item.getItemCode() != null ? item.getItemCode() : "N/A";
            String name = item.getName() != null ? item.getName() : "";
            String timeStr = java.time.LocalDateTime.now().toString().replace("T", " ");
            if (timeStr.length() > 19) timeStr = timeStr.substring(0, 19);

            String text = String.format(
                "📦 <b>[TRAX-ECO R&D ALERT]</b>\n" +
                "<b>Hành động:</b> %s (%s)\n" +
                "<b>Mã vật tư:</b> <code>%s</code>\n" +
                "<b>Tên:</b> %s\n" +
                "%s" +
                "⏰ <i>Thời gian: %s</i>",
                action, type, code, name,
                (detail != null && !detail.isEmpty() ? detail + "\n" : ""),
                timeStr
            );
            telegramService.sendNotification(text);
        } catch (Exception e) {
            logger.warn("Telegram alert failed: {}", e.getMessage());
        }
    }

    public Map<String, Object> uploadImage(MultipartFile file) throws Exception {
        try {
            Path uploadPath = Paths.get(uploadDir);
            if (!Files.exists(uploadPath)) {
                Files.createDirectories(uploadPath); 
            }

            String originalFilename = file.getOriginalFilename();
            String extension = "";
            if (originalFilename != null && originalFilename.contains(".")) {
                extension = originalFilename.substring(originalFilename.lastIndexOf("."));
            }
            
            String uniqueFileName = UUID.randomUUID().toString() + extension;
            Path destinationFile = uploadPath.resolve(uniqueFileName);
            
            // Native Java NIO Copy
            Files.copy(file.getInputStream(), destinationFile, StandardCopyOption.REPLACE_EXISTING);
            
            String publicUrl = "/api/rd-items/images/" + uniqueFileName;
            Map<String, Object> response = new HashMap<>();
            response.put("url", publicUrl);
            return response;
        } catch (Exception ex) {
            logger.error("Could not store image.", ex);
            throw new Exception("Lỗi khi ghi file mạng LAN: " + ex.getMessage());
        }
    }

    public byte[] getImageBytes(String filename) throws Exception {
        Path filePath = Paths.get(uploadDir).resolve(filename).normalize();
        return Files.readAllBytes(filePath);
    }

    @Transactional(readOnly = true)
    public Page<ItemDto> search(String itemType, String keyword, String itemCode, String category,
                                String supplierName, String color, String origin, String location,
                                String holder, Long parentId, String garmentCategory, String sportCategory, String styleNo, String sampleStage, int page, int size) {
        String it  = nullIfBlank(itemType);
        String kw  = nullIfBlank(keyword);
        String ic  = nullIfBlank(itemCode);
        String cat = nullIfBlank(category);
        String sup = nullIfBlank(supplierName);
        String col = nullIfBlank(color);
        String ori = nullIfBlank(origin);
        String loc = nullIfBlank(location);
        
        String hld = nullIfBlank(holder);
        String gc = nullIfBlank(garmentCategory);
        String sc = nullIfBlank(sportCategory);
        String sn = nullIfBlank(styleNo);
        String ss = nullIfBlank(sampleStage);

        StringBuilder jpql = new StringBuilder("SELECT i FROM Item i");
        if (col != null || kw != null || gc != null || sc != null || sn != null || ss != null) {
            jpql.append(" LEFT JOIN ItemFabric f ON f.itemId = i.id LEFT JOIN ItemAccessory a ON a.itemId = i.id LEFT JOIN ItemProduct p ON p.itemId = i.id");
        }
        jpql.append(" WHERE i.isDeleted = false");
        Map<String, Object> params = new HashMap<>();

        if (it != null) {
            jpql.append(" AND i.itemType = :itemType");
            params.put("itemType", it);
        }
        if (parentId != null) {
            jpql.append(" AND i.parentId = :parentId");
            params.put("parentId", parentId);
        }
        if (kw != null) {
            jpql.append(" AND (LOWER(i.name) LIKE LOWER(:kw) " +
                        "OR LOWER(i.itemCode) LIKE LOWER(:kw) " +
                        "OR LOWER(i.category) LIKE LOWER(:kw) " +
                        "OR LOWER(i.description) LIKE LOWER(:kw) " +
                        "OR LOWER(a.specification) LIKE LOWER(:kw) " +
                        "OR LOWER(a.composition) LIKE LOWER(:kw) " +
                        "OR LOWER(a.description) LIKE LOWER(:kw) " +
                        "OR LOWER(a.size) LIKE LOWER(:kw) " +
                        "OR LOWER(a.color) LIKE LOWER(:kw) " +
                        "OR LOWER(f.structure) LIKE LOWER(:kw) " +
                        "OR LOWER(f.fabricName) LIKE LOWER(:kw) " +
                        "OR LOWER(f.composition) LIKE LOWER(:kw) " +
                        "OR LOWER(f.function) LIKE LOWER(:kw) " +
                        "OR LOWER(f.colorName) LIKE LOWER(:kw) " +
                        "OR LOWER(p.color) LIKE LOWER(:kw) " +
                        "OR LOWER(p.projectName) LIKE LOWER(:kw) " +
                        "OR LOWER(p.garmentCategory) LIKE LOWER(:kw) " +
                        "OR LOWER(p.sportCategory) LIKE LOWER(:kw) " +
                        "OR LOWER(p.styleName) LIKE LOWER(:kw) " +
                        "OR LOWER(p.styleNo) LIKE LOWER(:kw))");
            params.put("kw", "%" + kw.trim() + "%");
        }

        addLikeOrCondition(jpql, params, "ic", "itemCode", ic);
        if (cat != null) {
            if ("GARMENT".equalsIgnoreCase(cat)) {
                jpql.append(" AND (LOWER(i.category) LIKE :cat OR i.category IS NULL OR i.category = '')");
                params.put("cat", "%garment%");
            } else {
                addLikeOrCondition(jpql, params, "cat", "category", cat);
            }
        }
        addLikeOrCondition(jpql, params, "sup", "supplierName", sup);

        if (gc != null) {
            String[] parts = gc.split(",");
            jpql.append(" AND (");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) jpql.append(" OR ");
                String pAlias = "gc" + i;
                jpql.append("(LOWER(p.garmentCategory) LIKE LOWER(:").append(pAlias)
                    .append(") OR LOWER(i.category) LIKE LOWER(:").append(pAlias).append("))");
                params.put(pAlias, "%" + parts[i].trim() + "%");
            }
            jpql.append(")");
        }
        if (sc != null) {
            String[] parts = sc.split(",");
            jpql.append(" AND (");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) jpql.append(" OR ");
                String pAlias = "sc" + i;
                jpql.append("LOWER(p.sportCategory) LIKE LOWER(:").append(pAlias).append(")");
                params.put(pAlias, "%" + parts[i].trim() + "%");
            }
            jpql.append(")");
        }
        if (sn != null) {
            String[] parts = sn.split(",");
            jpql.append(" AND (");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) jpql.append(" OR ");
                String pAlias = "sn" + i;
                jpql.append("(LOWER(p.styleNo) LIKE LOWER(:").append(pAlias)
                    .append(") OR LOWER(i.itemCode) LIKE LOWER(:").append(pAlias).append("))");
                params.put(pAlias, "%" + parts[i].trim() + "%");
            }
            jpql.append(")");
        }
        if (ss != null) {
            String[] parts = ss.split(",");
            jpql.append(" AND (");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) jpql.append(" OR ");
                String pAlias = "ss" + i;
                jpql.append("LOWER(p.sampleStage) LIKE LOWER(:").append(pAlias).append(")");
                params.put(pAlias, "%" + parts[i].trim() + "%");
            }
            jpql.append(")");
        }

        if (col != null) {
            String cleanedValue = col.trim();
            if (cleanedValue.startsWith("[") && cleanedValue.endsWith("]")) {
                cleanedValue = cleanedValue.substring(1, cleanedValue.length() - 1);
            }
            String[] parts = cleanedValue.split(",");
            if (parts.length == 1) {
                jpql.append(" AND (LOWER(f.colorName) LIKE LOWER(:col) OR LOWER(a.color) LIKE LOWER(:col) OR LOWER(p.color) LIKE LOWER(:col))");
                params.put("col", "%" + parts[0].trim() + "%");
            } else {
                jpql.append(" AND (");
                for (int i = 0; i < parts.length; i++) {
                    if (i > 0) jpql.append(" OR ");
                    String pAlias = "col" + i;
                    jpql.append("(LOWER(f.colorName) LIKE LOWER(:").append(pAlias)
                        .append(") OR LOWER(a.color) LIKE LOWER(:").append(pAlias)
                        .append(") OR LOWER(p.color) LIKE LOWER(:").append(pAlias).append("))");
                    params.put(pAlias, "%" + parts[i].trim() + "%");
                }
                jpql.append(")");
            }
        }

        addLikeOrCondition(jpql, params, "ori", "origin", ori);
        addLikeOrCondition(jpql, params, "loc", "location", loc);
        addLikeOrCondition(jpql, params, "hld", "holder", hld);

        // 1. COUNT Query to get total elements
        String countJpql = jpql.toString().replace("SELECT i FROM Item i", "SELECT COUNT(i) FROM Item i");
        jakarta.persistence.TypedQuery<Long> countQuery = entityManager.createQuery(countJpql, Long.class);
        params.forEach(countQuery::setParameter);
        long total = countQuery.getSingleResult();

        // 2. Eagerly fetch masterItem to eliminate 1,500+ N+1 lazy queries + Order By for SQL Server 2008 pagination
        String dataJpql = jpql.toString().replace("SELECT i FROM Item i", "SELECT i FROM Item i LEFT JOIN FETCH i.masterItem")
                + " ORDER BY i.createdAt DESC";
        jakarta.persistence.TypedQuery<Item> query = entityManager.createQuery(dataJpql, Item.class);
        params.forEach(query::setParameter);
        
        List<Item> allItems = query.getResultList();
        int fromIndex = Math.min(page * size, allItems.size());
        int toIndex = Math.min(fromIndex + size, allItems.size());
        List<Item> paged = allItems.subList(fromIndex, toIndex);

        org.springframework.data.domain.Sort sort = org.springframework.data.domain.Sort.by("createdAt").descending();
        Pageable pageable = PageRequest.of(page, size, sort);
        return new PageImpl<>(toDtoList(paged), pageable, total);
    }

    // ── Get by ID ─────────────────────────────────────────
    @Transactional(readOnly = true)
    public ItemDto getById(Long id) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));
        return toDto(item);
    }

    // ── Get by QR ─────────────────────────────────────────
    @Transactional(readOnly = true)
    public ItemDto getByQrCode(String qrCode) {
        UUID uuid = UUID.fromString(qrCode);
        Item item = itemRepo.findByQrCodeAndIsDeletedFalse(uuid)
                .orElseThrow(() -> new RuntimeException("Item not found for QR: " + qrCode));
        return toDto(item);
    }

    @Transactional(readOnly = true)
    public List<ItemDto> getChildren(Long parentId) {
        return toDtoList(itemRepo.findByParentIdAndIsDeletedFalse(parentId));
    }

    // ── Create ────────────────────────────────────────────
    @Transactional
    public ItemDto create(ItemDto dto) {
        MasterItem master = null;
        if ((dto.getName() != null && !dto.getName().trim().isEmpty()) || 
            (dto.getDescription() != null && !dto.getDescription().trim().isEmpty())) {
            master = MasterItem.builder()
                    .itemType(dto.getItemType() != null ? dto.getItemType() : "FABRIC")
                    .name(dto.getName())
                    .description(dto.getDescription())
                    .isDeleted(false)
                    .build();
            master = masterItemRepo.save(master);
        }

        String cat = dto.getCategory();
        if ((cat == null || cat.isBlank()) && dto.getAccessory() != null && dto.getAccessory().getSpecification() != null) {
            cat = dto.getAccessory().getSpecification();
        }

        Item item = Item.builder()
                .masterItem(master)
                .itemType(dto.getItemType() != null ? dto.getItemType() : "FABRIC")
                .itemCode(dto.getItemCode())
                .name(dto.getName())
                .description(dto.getDescription())
                .category(cat)
                .supplierName(dto.getSupplierName())
                .origin(dto.getOrigin())
                .price(dto.getPrice())
                .currency(dto.getCurrency() != null ? dto.getCurrency() : "USD")
                .priceUnit(dto.getPriceUnit())
                .moqMcq(dto.getMoqMcq())
                .moqMcqUnit(dto.getMoqMcqUnit())
                .mcqSurcharge(dto.getMcqSurcharge())
                .moqSurcharge(dto.getMoqSurcharge())
                .leadTime(dto.getLeadTime())
                .surchargeStr(dto.getSurchargeStr())
                .leadtimeWithGreige(dto.getLeadtimeWithGreige())
                .leadtimeWithoutGreige(dto.getLeadtimeWithoutGreige())
                .customer(dto.getCustomer())
                .priceHistory(dto.getPriceHistory())
                .quantity(dto.getQuantity() != null ? dto.getQuantity() : BigDecimal.ZERO)
                .quantityUnit(dto.getQuantityUnit())
                .location(dto.getLocation())
                .mainImage(dto.getMainImage())
                .stickerImage(dto.getStickerImage())
                .holder(dto.getHolder())
                .remark(dto.getRemark())
                .parentId(dto.getParentId())
                .isDeleted(false)
                .build();
        item = itemRepo.save(item);
        saveExtensions(item, dto);
        sendTelegramAlert("Tạo mới vật tư", item, "<b>Nhà cung cấp:</b> " + (item.getSupplierName() != null ? item.getSupplierName() : "N/A"));
        return toDto(item);
    }

    // ── Update ────────────────────────────────────────────
    @Transactional
    public ItemDto update(Long id, ItemDto dto) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));
        applyChanges(item, dto);
        
        if (item.getMasterItem() != null) {
            MasterItem master = item.getMasterItem();
            if (dto.getName() != null) master.setName(nullIfBlank(dto.getName()));
            if (dto.getDescription() != null) master.setDescription(nullIfBlank(dto.getDescription()));
            masterItemRepo.save(master);
        } else {
            if ((dto.getName() != null && !dto.getName().trim().isEmpty()) || 
                (dto.getDescription() != null && !dto.getDescription().trim().isEmpty())) {
                MasterItem master = MasterItem.builder()
                        .itemType(dto.getItemType() != null ? dto.getItemType() : item.getItemType())
                        .name(dto.getName())
                        .description(dto.getDescription())
                        .isDeleted(false)
                        .build();
                master = masterItemRepo.save(master);
                item.setMasterItem(master);
            }
        }
        
        itemRepo.save(item);
        saveExtensions(item, dto);
        sendTelegramAlert("Cập nhật vật tư", item, null);
        return toDto(item);
    }

    // ── Soft Delete ───────────────────────────────────────
    @Transactional
    public void softDelete(Long id) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));
        item.setIsDeleted(true);
        itemRepo.save(item);
        sendTelegramAlert("Xóa vật tư", item, null);
    }

    // ── Scan Out ──────────────────────────────────────────
    @Transactional
    public void scanOut(Long id, ScanOutRequest req) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));

        BigDecimal current = item.getQuantity() != null ? item.getQuantity() : BigDecimal.ZERO;
        BigDecimal change = req.getQtyChanged() != null ? req.getQtyChanged() : BigDecimal.ONE;

        if (current.compareTo(change) < 0) {
            throw new RuntimeException("Scan Out quantity exceeds current stock");
        }

        item.setQuantity(current.subtract(change));
        BigDecimal currentBorrowed = item.getBorrowedQty() != null ? item.getBorrowedQty() : BigDecimal.ZERO;
        item.setBorrowedQty(currentBorrowed.add(change));
        itemRepo.save(item);

        ItemScanLog log = ItemScanLog.builder()
                .item(item)
                .action("SCAN_OUT")
                .qtyChanged(change.negate())
                .holder(req.getHolder())
                .locationFrom(item.getLocation())
                .note(req.getNote())
                .photoUrl(req.getPhotoUrl())
                .build();
        scanLogRepo.save(log);
        sendTelegramAlert("Quét Mượn (Scan Out)", item, "<b>Người mượn:</b> " + (req.getHolder() != null ? req.getHolder() : "N/A") + "\n<b>Số lượng mượn:</b> " + change);
    }

    // ── Scan In ───────────────────────────────────────────
    @Transactional
    public void scanIn(Long id, ScanOutRequest req) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));

        BigDecimal current = item.getQuantity() != null ? item.getQuantity() : BigDecimal.ZERO;
        BigDecimal change = req.getQtyChanged() != null ? req.getQtyChanged() : BigDecimal.ONE;

        BigDecimal currentBorrowed = item.getBorrowedQty() != null ? item.getBorrowedQty() : BigDecimal.ZERO;
        if (currentBorrowed.compareTo(change) < 0) {
            throw new RuntimeException("Scan In quantity exceeds currently borrowed quantity. (Borrowed: " + currentBorrowed + ")");
        }

        item.setQuantity(current.add(change));
        item.setBorrowedQty(currentBorrowed.subtract(change));
        itemRepo.save(item);

        ItemScanLog log = ItemScanLog.builder()
                .item(item)
                .action("SCAN_IN")
                .qtyChanged(change)
                .holder(req.getHolder())
                .locationFrom(item.getLocation())
                .note(req.getNote())
                .photoUrl(req.getPhotoUrl())
                .build();
        scanLogRepo.save(log);
        sendTelegramAlert("Quét Trả (Scan In)", item, "<b>Người trả:</b> " + (req.getHolder() != null ? req.getHolder() : "N/A") + "\n<b>Số lượng trả:</b> " + change);
    }

    @Transactional(readOnly = true)
    public List<com.trax.eco.rdml.dto.ScanLogDto> getScanLogs(Long itemId) {
        return scanLogRepo.findByItemIdOrderByScannedAtDesc(itemId)
                .stream()
                .map(this::mapToScanLogDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<com.trax.eco.rdml.dto.ScanLogDto> getRecentScanLogs() {
        return scanLogRepo.findTop20ByOrderByScannedAtDesc()
                .stream()
                .map(this::mapToScanLogDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<com.trax.eco.rdml.dto.ScanLogDto> searchScanLogs(LocalDateTime startDate, LocalDateTime endDate, String itemType, String actionType, String keyword, Pageable pageable) {
        List<com.trax.eco.rdml.dto.ScanLogDto> allLogs = scanLogRepo.searchLogs(startDate, endDate, itemType, actionType, keyword);
        int page = pageable.getPageNumber();
        int size = pageable.getPageSize();
        int fromIndex = Math.min(page * size, allLogs.size());
        int toIndex = Math.min(fromIndex + size, allLogs.size());
        List<com.trax.eco.rdml.dto.ScanLogDto> paged = allLogs.subList(fromIndex, toIndex);
        return new PageImpl<>(paged, pageable, allLogs.size());
    }

    @Transactional(readOnly = true)
    public List<String> getOptions(String field) {
        if ("usage".equals(field)) {
            List<String> compositions = entityManager.createQuery(
                "SELECT p.mainComposition FROM ItemProduct p WHERE p.mainComposition IS NOT NULL AND p.mainComposition != ''", 
                String.class
            ).getResultList();
            java.util.Set<String> usages = new java.util.LinkedHashSet<>();
            usages.add("Main Fabric");
            usages.add("Lining Fabric");
            usages.add("Accessory");
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            for (String comp : compositions) {
                if (comp.startsWith("[")) {
                    try {
                        com.fasterxml.jackson.databind.JsonNode root = mapper.readTree(comp);
                        if (root.isArray()) {
                            for (com.fasterxml.jackson.databind.JsonNode node : root) {
                                com.fasterxml.jackson.databind.JsonNode uNode = node.get("usage");
                                if (uNode != null && uNode.isTextual()) {
                                    String u = uNode.asText().trim();
                                    if (!u.isEmpty()) {
                                        usages.add(u);
                                    }
                                }
                            }
                        }
                    } catch (Exception e) {
                        // ignore
                    }
                }
            }
            return new java.util.ArrayList<>(usages);
        }

        // Product fields
        if ("garmentCategory".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT p.garmentCategory FROM ItemProduct p WHERE p.garmentCategory IS NOT NULL AND p.garmentCategory != ''", String.class).getResultList();
        }
        if ("sportCategory".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT p.sportCategory FROM ItemProduct p WHERE p.sportCategory IS NOT NULL AND p.sportCategory != ''", String.class).getResultList();
        }
        if ("sampleStage".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT p.sampleStage FROM ItemProduct p WHERE p.sampleStage IS NOT NULL AND p.sampleStage != ''", String.class).getResultList();
        }
        if ("allocation".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT p.allocation FROM ItemProduct p WHERE p.allocation IS NOT NULL AND p.allocation != ''", String.class).getResultList();
        }

        // Fabric fields
        if ("structure".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT f.structure FROM ItemFabric f WHERE f.structure IS NOT NULL AND f.structure != ''", String.class).getResultList();
        }
        if ("fabricName".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT f.fabricName FROM ItemFabric f WHERE f.fabricName IS NOT NULL AND f.fabricName != ''", String.class).getResultList();
        }
        if ("composition".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT f.composition FROM ItemFabric f WHERE f.composition IS NOT NULL AND f.composition != ''", String.class).getResultList();
        }
        if ("function".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT f.function FROM ItemFabric f WHERE f.function IS NOT NULL AND f.function != ''", String.class).getResultList();
        }
        if ("technology".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT f.technology FROM ItemFabric f WHERE f.technology IS NOT NULL AND f.technology != ''", String.class).getResultList();
        }

        // Common Item fields
        if ("currency".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT i.currency FROM Item i WHERE i.currency IS NOT NULL AND i.currency != '' AND i.isDeleted = false", String.class).getResultList();
        }
        if ("unit".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT i.priceUnit FROM Item i WHERE i.priceUnit IS NOT NULL AND i.priceUnit != '' AND i.isDeleted = false", String.class).getResultList();
        }
        if ("moq_unit".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT i.moqMcqUnit FROM Item i WHERE i.moqMcqUnit IS NOT NULL AND i.moqMcqUnit != '' AND i.isDeleted = false", String.class).getResultList();
        }
        if ("accessoryCategory".equals(field)) {
            return entityManager.createQuery("SELECT DISTINCT i.category FROM Item i WHERE i.itemType = 'ACCESSORY' AND i.category IS NOT NULL AND i.category != '' AND i.isDeleted = false", String.class).getResultList();
        }
        if ("color".equals(field)) {
            java.util.Set<String> colors = new java.util.LinkedHashSet<>();
            colors.add("Black");
            colors.add("White");
            colors.add("Navy");
            colors.add("Grey");
            try {
                List<String> fabricColors = entityManager.createQuery("SELECT DISTINCT f.colorName FROM ItemFabric f WHERE f.colorName IS NOT NULL AND f.colorName != ''", String.class).getResultList();
                List<String> accColors = entityManager.createQuery("SELECT DISTINCT a.color FROM ItemAccessory a WHERE a.color IS NOT NULL AND a.color != ''", String.class).getResultList();
                List<String> prodColors = entityManager.createQuery("SELECT DISTINCT p.color FROM ItemProduct p WHERE p.color IS NOT NULL AND p.color != ''", String.class).getResultList();
                colors.addAll(fabricColors);
                colors.addAll(accColors);
                colors.addAll(prodColors);
            } catch (Exception e) {
                // ignore
            }
            return new java.util.ArrayList<>(colors);
        }

        if (!java.util.Arrays.asList("category", "supplierName", "origin", "location").contains(field)) {
            return java.util.Collections.emptyList();
        }
        return entityManager.createQuery("SELECT DISTINCT i." + field + " FROM Item i WHERE i." + field + " IS NOT NULL AND i." + field + " != '' AND i.isDeleted = false", String.class).getResultList();
    }

    // ── Helpers ───────────────────────────────────────────
    private void applyChanges(Item item, ItemDto dto) {
        if (dto.getItemCode() != null) item.setItemCode(dto.getItemCode());
        if (dto.getName() != null) item.setName(nullIfBlank(dto.getName()));
        if (dto.getDescription() != null) item.setDescription(nullIfBlank(dto.getDescription()));
        String cat = dto.getCategory();
        if ((cat == null || cat.isBlank()) && dto.getAccessory() != null && dto.getAccessory().getSpecification() != null) {
            cat = dto.getAccessory().getSpecification();
        }
        if (cat != null) item.setCategory(nullIfBlank(cat));
        if (dto.getSupplierName() != null) item.setSupplierName(nullIfBlank(dto.getSupplierName()));
        if (dto.getOrigin() != null) item.setOrigin(nullIfBlank(dto.getOrigin()));
        if (dto.getPrice() != null) item.setPrice(dto.getPrice());
        if (dto.getCurrency() != null) item.setCurrency(dto.getCurrency());
        if (dto.getPriceUnit() != null) item.setPriceUnit(nullIfBlank(dto.getPriceUnit()));
        if (dto.getMoqMcq() != null) item.setMoqMcq(nullIfBlank(dto.getMoqMcq()));
        if (dto.getMoqMcqUnit() != null) item.setMoqMcqUnit(nullIfBlank(dto.getMoqMcqUnit()));
        if (dto.getMcqSurcharge() != null) item.setMcqSurcharge(dto.getMcqSurcharge());
        if (dto.getMoqSurcharge() != null) item.setMoqSurcharge(dto.getMoqSurcharge());
        if (dto.getLeadTime() != null) item.setLeadTime(nullIfBlank(dto.getLeadTime()));
        if (dto.getSurchargeStr() != null) item.setSurchargeStr(nullIfBlank(dto.getSurchargeStr()));
        if (dto.getLeadtimeWithGreige() != null) item.setLeadtimeWithGreige(nullIfBlank(dto.getLeadtimeWithGreige()));
        if (dto.getLeadtimeWithoutGreige() != null) item.setLeadtimeWithoutGreige(nullIfBlank(dto.getLeadtimeWithoutGreige()));
        if (dto.getCustomer() != null) item.setCustomer(nullIfBlank(dto.getCustomer()));
        if (dto.getPriceHistory() != null) item.setPriceHistory(nullIfBlank(dto.getPriceHistory()));
        if (dto.getQuantity() != null) item.setQuantity(dto.getQuantity());
        if (dto.getQuantityUnit() != null) item.setQuantityUnit(nullIfBlank(dto.getQuantityUnit()));
        if (dto.getLocation() != null) item.setLocation(nullIfBlank(dto.getLocation()));
        if (dto.getMainImage() != null) item.setMainImage(nullIfBlank(dto.getMainImage()));
        if (dto.getStickerImage() != null) item.setStickerImage(nullIfBlank(dto.getStickerImage()));
        if (dto.getHolder() != null) item.setHolder(nullIfBlank(dto.getHolder()));
        if (dto.getRemark() != null) item.setRemark(nullIfBlank(dto.getRemark()));
        if (dto.getParentId() != null) item.setParentId(dto.getParentId());
    }

    private void saveExtensions(Item item, ItemDto dto) {
        if (dto.getFabric() != null || dto.getHasSy() != null) {
            ItemFabric f = fabricRepo.findByItemId(item.getId()).orElse(ItemFabric.builder().item(item).build());
            if (dto.getFabric() != null) {
                if (dto.getFabric().getStructure() != null) f.setStructure(nullIfBlank(dto.getFabric().getStructure()));
                if (dto.getFabric().getFabricName() != null) f.setFabricName(nullIfBlank(dto.getFabric().getFabricName()));
                if (dto.getFabric().getComposition() != null) f.setComposition(nullIfBlank(dto.getFabric().getComposition()));
                if (dto.getFabric().getCompositionDetail() != null) f.setCompositionDetail(nullIfBlank(dto.getFabric().getCompositionDetail()));
                if (dto.getFabric().getFunction() != null) f.setFunction(nullIfBlank(dto.getFabric().getFunction()));
                if (dto.getFabric().getTechnology() != null) f.setTechnology(nullIfBlank(dto.getFabric().getTechnology()));
                if (dto.getFabric().getWeightGsm() != null) f.setWeightGsm(dto.getFabric().getWeightGsm());
                if (dto.getFabric().getCuttableWidth() != null) f.setCuttableWidth(dto.getFabric().getCuttableWidth());
                if (dto.getFabric().getColorName() != null) f.setColorName(nullIfBlank(dto.getFabric().getColorName()));
                if (dto.getFabric().getHasSy() != null) {
                    f.setHasSy(dto.getFabric().getHasSy());
                }
            }
            if (dto.getHasSy() != null) {
                f.setHasSy(dto.getHasSy());
            }
            fabricRepo.save(f);
        }

        if ("FABRIC".equalsIgnoreCase(item.getItemType())) {
            Boolean hasSyVal = (dto.getFabric() != null && dto.getFabric().getHasSy() != null)
                    ? dto.getFabric().getHasSy()
                    : dto.getHasSy();
            if (hasSyVal != null) {
                syncYardageChildItem(item, hasSyVal);
            }
        }
        if (dto.getAccessory() != null) {
            ItemAccessory a = accessoryRepo.findById(item.getId()).orElse(ItemAccessory.builder().item(item).build());
            String spec = dto.getAccessory().getSpecification() != null ? dto.getAccessory().getSpecification() : item.getCategory();
            if (spec != null) a.setSpecification(nullIfBlank(spec));
            if (dto.getAccessory().getComposition() != null) a.setComposition(dto.getAccessory().getComposition());
            if (dto.getAccessory().getDescription() != null) a.setDescription(dto.getAccessory().getDescription());
            if (dto.getAccessory().getSize() != null) a.setSize(dto.getAccessory().getSize());
            if (dto.getAccessory().getColor() != null) a.setColor(dto.getAccessory().getColor());
            if (dto.getAccessory().getWeightGsm() != null) a.setWeightGsm(dto.getAccessory().getWeightGsm());
            accessoryRepo.save(a);
        }
        if (dto.getPattern() != null) {
            ItemPattern p = patternRepo.findById(item.getId()).orElse(ItemPattern.builder().item(item).build());
            if (dto.getPattern().getStyleNo() != null) p.setStyleNo(dto.getPattern().getStyleNo());
            if (dto.getPattern().getSize() != null) p.setSize(dto.getPattern().getSize());
            if (dto.getPattern().getLocation() != null) p.setLocation(dto.getPattern().getLocation());
            patternRepo.save(p);
        }
        if (dto.getProduct() != null) {
            ItemProduct p = productRepo.findById(item.getId()).orElse(ItemProduct.builder().item(item).build());
            if (dto.getProduct().getProjectName() != null) p.setProjectName(dto.getProduct().getProjectName());
            if (dto.getProduct().getGarmentCategory() != null) p.setGarmentCategory(dto.getProduct().getGarmentCategory());
            if (dto.getProduct().getSportCategory() != null) p.setSportCategory(dto.getProduct().getSportCategory());
            if (dto.getProduct().getStyleNo() != null) p.setStyleNo(dto.getProduct().getStyleNo());
            if (dto.getProduct().getStyleName() != null) p.setStyleName(dto.getProduct().getStyleName());
            if (dto.getProduct().getSampleStage() != null) p.setSampleStage(dto.getProduct().getSampleStage());
            if (dto.getProduct().getColor() != null) p.setColor(dto.getProduct().getColor());
            if (dto.getProduct().getSize() != null) p.setSize(dto.getProduct().getSize());
            if (dto.getProduct().getGender() != null) p.setGender(dto.getProduct().getGender());
            if (dto.getProduct().getPatternMarker() != null) p.setPatternMarker(dto.getProduct().getPatternMarker());
            if (dto.getProduct().getAllocation() != null) p.setAllocation(dto.getProduct().getAllocation());
            if (dto.getProduct().getMainComposition() != null) p.setMainComposition(dto.getProduct().getMainComposition());
            if (dto.getProduct().getLiningComposition() != null) p.setLiningComposition(dto.getProduct().getLiningComposition());
            if (dto.getProduct().getFobPrice() != null) p.setFobPrice(dto.getProduct().getFobPrice());
            if (dto.getProduct().getGarmentTest() != null) p.setGarmentTest(dto.getProduct().getGarmentTest());
            if (dto.getProduct().getTechnology() != null) p.setTechnology(dto.getProduct().getTechnology());
            if (dto.getProduct().getSampleTagConfig() != null) {
                p.setSampleTagConfig(dto.getProduct().getSampleTagConfig());
            }
            productRepo.save(p);
        }
        if (dto.getCatalog() != null) {
            ItemCatalog c = catalogRepo.findById(item.getId()).orElse(ItemCatalog.builder().item(item).build());
            if (dto.getCatalog().getCatalogCode() != null) c.setCatalogCode(dto.getCatalog().getCatalogCode());
            if (dto.getCatalog().getCategory() != null) c.setCategory(dto.getCatalog().getCategory());
            if (dto.getCatalog().getDescription() != null) c.setDescription(dto.getCatalog().getDescription());
            catalogRepo.save(c);
        }
    }

    private void syncYardageChildItem(Item fabricItem, Boolean hasSy) {
        if (fabricItem == null || !"FABRIC".equalsIgnoreCase(fabricItem.getItemType())) {
            return;
        }

        List<Item> children = itemRepo.findByParentIdAndIsDeletedFalse(fabricItem.getId());
        List<Item> yardageChildren = children.stream()
                .filter(c -> "YARDAGE".equalsIgnoreCase(c.getItemType()))
                .collect(Collectors.toList());

        boolean shouldHaveSy = Boolean.TRUE.equals(hasSy);

        if (shouldHaveSy) {
            ItemFabric fab = fabricRepo.findByItemId(fabricItem.getId()).orElse(null);
            String colorVal = (fab != null && fab.getColorName() != null && !fab.getColorName().trim().isEmpty())
                    ? fab.getColorName()
                    : fabricItem.getCategory();

            String fabricNameVal = (fab != null && fab.getFabricName() != null && !fab.getFabricName().trim().isEmpty())
                    ? fab.getFabricName()
                    : (fabricItem.getName() != null && !fabricItem.getName().trim().isEmpty() ? fabricItem.getName() : fabricItem.getItemCode());

            String yardageCode = (fabricItem.getItemCode() != null && !fabricItem.getItemCode().trim().isEmpty())
                    ? fabricItem.getItemCode()
                    : "SY-" + fabricItem.getId();

            if (yardageChildren.isEmpty()) {
                Item yardageItem = Item.builder()
                        .masterItem(fabricItem.getMasterItem())
                        .itemType("YARDAGE")
                        .parentId(fabricItem.getId())
                        .itemCode(yardageCode)
                        .name(fabricNameVal)
                        .description(fabricItem.getDescription())
                        .category(colorVal)
                        .supplierName(fabricItem.getSupplierName())
                        .origin(fabricItem.getOrigin())
                        .price(fabricItem.getPrice())
                        .currency(fabricItem.getCurrency() != null ? fabricItem.getCurrency() : "USD")
                        .priceUnit(fabricItem.getPriceUnit())
                        .moqMcq(fabricItem.getMoqMcq())
                        .moqMcqUnit(fabricItem.getMoqMcqUnit())
                        .leadTime(fabricItem.getLeadTime())
                        .surchargeStr(fabricItem.getSurchargeStr())
                        .leadtimeWithGreige(fabricItem.getLeadtimeWithGreige())
                        .leadtimeWithoutGreige(fabricItem.getLeadtimeWithoutGreige())
                        .customer(fabricItem.getCustomer())
                        .priceHistory(fabricItem.getPriceHistory())
                        .quantity(BigDecimal.ZERO)
                        .quantityUnit("yds")
                        .location(fabricItem.getLocation())
                        .mainImage(fabricItem.getMainImage())
                        .stickerImage(fabricItem.getStickerImage())
                        .holder(fabricItem.getHolder())
                        .remark(fabricItem.getRemark())
                        .isDeleted(false)
                        .build();

                itemRepo.save(yardageItem);
                logger.info("Auto-created child YARDAGE item id={} for fabric id={}", yardageItem.getId(), fabricItem.getId());
            } else {
                for (Item yItem : yardageChildren) {
                    yItem.setItemCode(yardageCode);
                    yItem.setName(fabricNameVal);
                    yItem.setCategory(colorVal);
                    yItem.setSupplierName(fabricItem.getSupplierName());
                    yItem.setOrigin(fabricItem.getOrigin());
                    yItem.setLocation(fabricItem.getLocation());
                    yItem.setMainImage(fabricItem.getMainImage());
                    yItem.setQuantityUnit("yds");
                    itemRepo.save(yItem);
                }
            }
        } else {
            for (Item yItem : yardageChildren) {
                yItem.setIsDeleted(true);
                itemRepo.save(yItem);
                logger.info("Soft-deleted child YARDAGE item id={} because hasSy=false", yItem.getId());
            }
        }
    }

    private <T, ID> List<T> findInBatches(JpaRepository<T, ID> repo, Collection<ID> ids) {
        if (ids == null || ids.isEmpty()) return Collections.emptyList();
        List<ID> idList = new ArrayList<>(ids);
        List<T> results = new ArrayList<>(ids.size());
        int batchSize = 1000;
        for (int i = 0; i < idList.size(); i += batchSize) {
            List<ID> batch = idList.subList(i, Math.min(i + batchSize, idList.size()));
            results.addAll(repo.findAllById(batch));
        }
        return results;
    }

    public List<ItemDto> toDtoList(List<Item> items) {
        if (items == null || items.isEmpty()) {
            return Collections.emptyList();
        }

        Set<Long> fabricQueryIds = new HashSet<>();
        Set<Long> accessoryIds = new HashSet<>();
        Set<Long> patternIds = new HashSet<>();
        Set<Long> productIds = new HashSet<>();
        Set<Long> catalogIds = new HashSet<>();
        Set<Long> yardageParentIds = new HashSet<>();

        for (Item item : items) {
            String type = item.getItemType() != null ? item.getItemType().toUpperCase() : "";
            if ("PRODUCT".equals(type)) {
                productIds.add(item.getId());
            } else if ("FABRIC".equals(type)) {
                fabricQueryIds.add(item.getId());
            } else if ("YARDAGE".equals(type)) {
                fabricQueryIds.add(item.getId());
                if (item.getParentId() != null) {
                    fabricQueryIds.add(item.getParentId());
                    yardageParentIds.add(item.getParentId());
                }
            } else if ("ACCESSORY".equals(type)) {
                accessoryIds.add(item.getId());
            } else if ("PATTERN".equals(type)) {
                patternIds.add(item.getId());
            } else if ("CATALOG".equals(type)) {
                catalogIds.add(item.getId());
            } else {
                fabricQueryIds.add(item.getId());
                accessoryIds.add(item.getId());
                patternIds.add(item.getId());
                productIds.add(item.getId());
                catalogIds.add(item.getId());
            }
        }

        Map<Long, ItemFabric> fabricMap = fabricQueryIds.isEmpty() ? Collections.emptyMap() :
                findInBatches(fabricRepo, fabricQueryIds).stream()
                        .collect(Collectors.toMap(ItemFabric::getItemId, f -> f, (a, b) -> a));

        Map<Long, ItemAccessory> accessoryMap = accessoryIds.isEmpty() ? Collections.emptyMap() :
                findInBatches(accessoryRepo, accessoryIds).stream()
                        .collect(Collectors.toMap(ItemAccessory::getItemId, a -> a, (a, b) -> a));

        Map<Long, ItemPattern> patternMap = patternIds.isEmpty() ? Collections.emptyMap() :
                findInBatches(patternRepo, patternIds).stream()
                        .collect(Collectors.toMap(ItemPattern::getItemId, p -> p, (a, b) -> a));

        Map<Long, ItemProduct> productMap = productIds.isEmpty() ? Collections.emptyMap() :
                findInBatches(productRepo, productIds).stream()
                        .collect(Collectors.toMap(ItemProduct::getItemId, p -> p, (a, b) -> a));

        Map<Long, ItemCatalog> catalogMap = catalogIds.isEmpty() ? Collections.emptyMap() :
                findInBatches(catalogRepo, catalogIds).stream()
                        .collect(Collectors.toMap(ItemCatalog::getItemId, c -> c, (a, b) -> a));

        Map<Long, Item> parentItemMap = yardageParentIds.isEmpty() ? Collections.emptyMap() :
                findInBatches(itemRepo, yardageParentIds).stream()
                        .collect(Collectors.toMap(Item::getId, i -> i, (a, b) -> a));

        List<ItemDto> result = new ArrayList<>(items.size());
        for (Item item : items) {
            ItemDto dto = new ItemDto();
            dto.setId(item.getId());
            if (item.getMasterItem() != null) {
                dto.setMasterItemId(item.getMasterItem().getId());
                dto.setMasterItemName(item.getMasterItem().getName());
            }
            dto.setItemType(item.getItemType());
            dto.setItemCode(item.getItemCode());
            dto.setName(item.getName());
            dto.setDescription(item.getDescription());
            dto.setStickerImage(item.getStickerImage());
            dto.setMainImage(item.getMainImage());
            dto.setCategory(item.getCategory());
            dto.setSupplierName(item.getSupplierName());
            dto.setOrigin(item.getOrigin());
            dto.setPrice(item.getPrice());
            dto.setCurrency(item.getCurrency());
            dto.setPriceUnit(item.getPriceUnit());
            dto.setMoqMcq(item.getMoqMcq());
            dto.setMoqMcqUnit(item.getMoqMcqUnit());
            dto.setMcqSurcharge(item.getMcqSurcharge());
            dto.setMoqSurcharge(item.getMoqSurcharge());
            dto.setLeadTime(item.getLeadTime());
            dto.setSurchargeStr(item.getSurchargeStr());
            dto.setLeadtimeWithGreige(item.getLeadtimeWithGreige());
            dto.setLeadtimeWithoutGreige(item.getLeadtimeWithoutGreige());
            dto.setCustomer(item.getCustomer());
            dto.setPriceHistory(item.getPriceHistory());
            dto.setQuantity(item.getQuantity());
            dto.setQuantityUnit(item.getQuantityUnit());
            dto.setLocation(item.getLocation());
            dto.setHolder(item.getHolder());
            dto.setRemark(item.getRemark());
            dto.setIsDeleted(item.getIsDeleted());
            dto.setCreatedAt(item.getCreatedAt());
            dto.setUpdatedAt(item.getUpdatedAt());
            dto.setQrCode(item.getQrCode());
            dto.setParentId(item.getParentId());

            ItemFabric ownFabric = fabricMap.get(item.getId());
            ItemFabric parentFabric = (item.getParentId() != null && "YARDAGE".equalsIgnoreCase(item.getItemType()))
                    ? fabricMap.get(item.getParentId())
                    : null;
            ItemFabric f = parentFabric != null ? parentFabric : ownFabric;
            if (ownFabric != null || parentFabric != null) {
                ItemDto.FabricDto fd = new ItemDto.FabricDto();
                fd.setStructure(firstNonBlank(parentFabric != null ? parentFabric.getStructure() : null, ownFabric != null ? ownFabric.getStructure() : null));
                fd.setFabricName(firstNonBlank(parentFabric != null ? parentFabric.getFabricName() : null, ownFabric != null ? ownFabric.getFabricName() : null));
                fd.setComposition(firstNonBlank(parentFabric != null ? parentFabric.getComposition() : null, ownFabric != null ? ownFabric.getComposition() : null));
                fd.setCompositionDetail(firstNonBlank(parentFabric != null ? parentFabric.getCompositionDetail() : null, ownFabric != null ? ownFabric.getCompositionDetail() : null));
                fd.setFunction(parentFabric != null ? parentFabric.getFunction() : (ownFabric != null ? ownFabric.getFunction() : null));
                fd.setTechnology(parentFabric != null ? parentFabric.getTechnology() : (ownFabric != null ? ownFabric.getTechnology() : null));
                fd.setWeightGsm(ownFabric != null && ownFabric.getWeightGsm() != null ? ownFabric.getWeightGsm() : (parentFabric != null ? parentFabric.getWeightGsm() : null));
                fd.setCuttableWidth(ownFabric != null && ownFabric.getCuttableWidth() != null ? ownFabric.getCuttableWidth() : (parentFabric != null ? parentFabric.getCuttableWidth() : null));
                fd.setColorName(firstNonBlank(ownFabric != null ? ownFabric.getColorName() : null, parentFabric != null ? parentFabric.getColorName() : null));
                fd.setHasSy(f != null ? f.getHasSy() : null);
                dto.setFabric(fd);
                dto.setHasSy(f != null ? f.getHasSy() : null);
            }

            if ("YARDAGE".equalsIgnoreCase(item.getItemType()) && item.getParentId() != null) {
                Item parent = parentItemMap.get(item.getParentId());
                if (parent != null) {
                    if (dto.getMainImage() == null || dto.getMainImage().isBlank()) {
                        dto.setMainImage(parent.getMainImage());
                    }
                    if (dto.getStickerImage() == null || dto.getStickerImage().isBlank()) {
                        dto.setStickerImage(parent.getStickerImage());
                    }
                    if (dto.getOrigin() == null || dto.getOrigin().isBlank()) {
                        dto.setOrigin(parent.getOrigin());
                    }
                    if (dto.getSupplierName() == null || dto.getSupplierName().isBlank()) {
                        dto.setSupplierName(parent.getSupplierName());
                    }
                }
            }

            ItemAccessory a = accessoryMap.get(item.getId());
            if (a != null) {
                ItemDto.AccessoryDto ad = new ItemDto.AccessoryDto();
                ad.setSpecification(a.getSpecification() != null && !a.getSpecification().isBlank() ? a.getSpecification() : item.getCategory());
                ad.setComposition(a.getComposition());
                ad.setDescription(a.getDescription());
                ad.setSize(a.getSize());
                ad.setColor(a.getColor());
                ad.setWeightGsm(a.getWeightGsm());
                dto.setAccessory(ad);
            } else if ("ACCESSORY".equalsIgnoreCase(item.getItemType()) && item.getCategory() != null && !item.getCategory().isBlank()) {
                ItemDto.AccessoryDto ad = new ItemDto.AccessoryDto();
                ad.setSpecification(item.getCategory());
                dto.setAccessory(ad);
            }

            ItemPattern p = patternMap.get(item.getId());
            if (p != null) {
                ItemDto.PatternDto pd = new ItemDto.PatternDto();
                pd.setStyleNo(p.getStyleNo());
                pd.setSize(p.getSize());
                pd.setLocation(p.getLocation());
                dto.setPattern(pd);
            }

            ItemProduct prod = productMap.get(item.getId());
            if (prod != null) {
                ItemDto.ProductDto pd = new ItemDto.ProductDto();
                pd.setProjectName(prod.getProjectName());
                pd.setGarmentCategory(prod.getGarmentCategory());
                pd.setSportCategory(prod.getSportCategory());
                pd.setStyleNo(prod.getStyleNo());
                pd.setStyleName(prod.getStyleName());
                pd.setSampleStage(prod.getSampleStage());
                pd.setColor(prod.getColor());
                pd.setSize(prod.getSize());
                pd.setGender(prod.getGender());
                pd.setPatternMarker(prod.getPatternMarker());
                pd.setAllocation(prod.getAllocation());
                pd.setMainComposition(prod.getMainComposition());
                pd.setLiningComposition(prod.getLiningComposition());
                pd.setFobPrice(prod.getFobPrice());
                pd.setGarmentTest(prod.getGarmentTest());
                pd.setTechnology(prod.getTechnology());
                pd.setSampleTagConfig(prod.getSampleTagConfig());
                dto.setProduct(pd);
            }

            ItemCatalog c = catalogMap.get(item.getId());
            if (c != null) {
                ItemDto.CatalogDto cd = new ItemDto.CatalogDto();
                cd.setCatalogCode(c.getCatalogCode());
                cd.setCategory(c.getCategory());
                cd.setDescription(c.getDescription());
                dto.setCatalog(cd);
            }

            result.add(dto);
        }
        return result;
    }

    public ItemDto toDto(Item item) {
        if (item == null) return null;
        List<ItemDto> list = toDtoList(Collections.singletonList(item));
        return list.isEmpty() ? null : list.get(0);
    }

    private String nullIfBlank(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }

    private String firstNonBlank(String primary, String fallback) {
        if (primary != null && !primary.isBlank()) {
            return primary;
        }
        return (fallback != null && !fallback.isBlank()) ? fallback : primary;
    }

    private com.trax.eco.rdml.dto.ScanLogDto mapToScanLogDto(ItemScanLog l) {
        return new com.trax.eco.rdml.dto.ScanLogDto(
            l.getId(),
            l.getItem() != null ? l.getItem().getId() : null,
            l.getItem() != null ? l.getItem().getItemCode() : null,
            l.getItem() != null ? l.getItem().getName() : null,
            l.getItem() != null ? l.getItem().getItemType() : null,
            l.getQtyChanged(),
            l.getHolder(),
            l.getNote(),
            l.getScannedAt(),
            l.getAction(),
            l.getPhotoUrl()
        );
    }

    private void addLikeOrCondition(StringBuilder jpql, Map<String, Object> params, String fieldAlias, String dbColumn, String value) {
        if (value == null || value.trim().isEmpty()) return;
        String cleanedValue = value.trim();
        if (cleanedValue.startsWith("[") && cleanedValue.endsWith("]")) {
            cleanedValue = cleanedValue.substring(1, cleanedValue.length() - 1);
        }
        String[] parts = cleanedValue.split(",");
        if (parts.length == 1) {
            jpql.append(" AND LOWER(i.").append(dbColumn).append(") LIKE LOWER(:").append(fieldAlias).append(")");
            params.put(fieldAlias, "%" + parts[0].trim() + "%");
        } else {
            jpql.append(" AND (");
            for (int i = 0; i < parts.length; i++) {
                if (i > 0) jpql.append(" OR ");
                String pAlias = fieldAlias + i;
                jpql.append("LOWER(i.").append(dbColumn).append(") LIKE LOWER(:").append(pAlias).append(")");
                params.put(pAlias, "%" + parts[i].trim() + "%");
            }
            jpql.append(")");
        }
    }

    @Transactional(readOnly = true)
    public boolean checkDuplicateCode(String itemCode, String itemType, Long excludeId) {
        if (itemCode == null || itemCode.trim().isEmpty()) {
            return false;
        }
        if ("PRODUCT".equalsIgnoreCase(itemType) || "YARDAGE".equalsIgnoreCase(itemType) || "ACCESSORY".equalsIgnoreCase(itemType)) {
            // Allow duplicate itemCode / styleNo for PRODUCT/Garment items
            return false;
        }
        if (excludeId != null) {
            return itemRepo.existsByItemCodeAndItemTypeAndIdNotAndIsDeletedFalse(itemCode.trim(), itemType, excludeId);
        } else {
            return itemRepo.existsByItemCodeAndItemTypeAndIsDeletedFalse(itemCode.trim(), itemType);
        }
    }
}
