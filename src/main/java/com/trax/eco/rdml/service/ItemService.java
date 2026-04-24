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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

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

    private static final Logger logger = LoggerFactory.getLogger(ItemService.class);
    private static final String UPLOAD_DIR = "\\\\192.168.1.248\\qc f1\\RDMaterialLib\\item_images";

    public Map<String, Object> uploadImage(MultipartFile file) throws Exception {
        try {
            Path uploadPath = Paths.get(UPLOAD_DIR);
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
        Path filePath = Paths.get(UPLOAD_DIR).resolve(filename).normalize();
        return Files.readAllBytes(filePath);
    }

    // ── List / Search ─────────────────────────────────────
    @Transactional(readOnly = true)
    public Page<ItemDto> search(String itemType, String keyword, String category,
                                String supplierName, String origin, String location,
                                String holder, int page, int size) {
        String it  = nullIfBlank(itemType);
        String kw  = nullIfBlank(keyword);
        String cat = nullIfBlank(category);
        String sup = nullIfBlank(supplierName);
        String ori = nullIfBlank(origin);
        String loc = nullIfBlank(location);
        String hld = nullIfBlank(holder);

        StringBuilder jpql = new StringBuilder("SELECT i FROM Item i WHERE i.isDeleted = false");
        Map<String, Object> params = new HashMap<>();

        if (it != null) {
            jpql.append(" AND i.itemType = :itemType");
            params.put("itemType", it);
        }
        if (kw != null) {
            jpql.append(" AND (LOWER(i.name) LIKE LOWER(:kw) OR LOWER(i.itemCode) LIKE LOWER(:kw))");
            params.put("kw", "%" + kw.trim() + "%");
        }
        if (cat != null) {
            jpql.append(" AND LOWER(i.category) LIKE LOWER(:cat)");
            params.put("cat", "%" + cat.trim() + "%");
        }
        if (sup != null) {
            jpql.append(" AND LOWER(i.supplierName) LIKE LOWER(:sup)");
            params.put("sup", "%" + sup.trim() + "%");
        }
        if (ori != null) {
            jpql.append(" AND LOWER(i.origin) LIKE LOWER(:ori)");
            params.put("ori", "%" + ori.trim() + "%");
        }
        if (loc != null) {
            jpql.append(" AND LOWER(i.location) LIKE LOWER(:loc)");
            params.put("loc", "%" + loc.trim() + "%");
        }
        if (hld != null) {
            jpql.append(" AND LOWER(i.holder) LIKE LOWER(:hld)");
            params.put("hld", "%" + hld.trim() + "%");
        }

        jpql.append(" ORDER BY i.createdAt DESC");

        jakarta.persistence.TypedQuery<Item> query = entityManager.createQuery(jpql.toString(), Item.class);
        params.forEach(query::setParameter);

        List<Item> all = query.getResultList();
        long total = all.size();
        int fromIdx = Math.min(page * size, (int) total);
        int toIdx   = Math.min(fromIdx + size, (int) total);
        List<Item> paged = all.subList(fromIdx, toIdx);

        org.springframework.data.domain.Sort sort = org.springframework.data.domain.Sort.by("createdAt").descending();
        Pageable pageable = PageRequest.of(page, size, sort);
        return new PageImpl<>(paged.stream().map(this::toDto).toList(), pageable, total);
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

    // ── Create ────────────────────────────────────────────
    @Transactional
    public ItemDto create(ItemDto dto) {
        MasterItem master = MasterItem.builder()
                .itemType(dto.getItemType() != null ? dto.getItemType() : "FABRIC")
                .name(dto.getName())
                .description(dto.getDescription())
                .isDeleted(false)
                .build();
        master = masterItemRepo.save(master);

        Item item = Item.builder()
                .masterItem(master)
                .itemType(dto.getItemType() != null ? dto.getItemType() : "FABRIC")
                .itemCode(dto.getItemCode())
                .name(dto.getName())
                .description(dto.getDescription())
                .category(dto.getCategory())
                .supplierName(dto.getSupplierName())
                .origin(dto.getOrigin())
                .price(dto.getPrice())
                .currency(dto.getCurrency() != null ? dto.getCurrency() : "USD")
                .priceUnit(dto.getPriceUnit())
                .moqMcq(dto.getMoqMcq())
                .moqMcqUnit(dto.getMoqMcqUnit())
                .mcqSurcharge(dto.getMcqSurcharge())
                .moqSurcharge(dto.getMoqSurcharge())
                .quantity(dto.getQuantity() != null ? dto.getQuantity() : BigDecimal.ZERO)
                .location(dto.getLocation())
                .mainImage(dto.getMainImage())
                .stickerImage(dto.getStickerImage())
                .holder(dto.getHolder())
                .remark(dto.getRemark())
                .isDeleted(false)
                .build();
        item = itemRepo.save(item);
        saveExtensions(item, dto);
        return toDto(item);
    }

    // ── Update ────────────────────────────────────────────
    @Transactional
    public ItemDto update(Long id, ItemDto dto) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));
        applyChanges(item, dto);
        itemRepo.save(item);
        saveExtensions(item, dto);
        return toDto(item);
    }

    // ── Soft Delete ───────────────────────────────────────
    @Transactional
    public void softDelete(Long id) {
        Item item = itemRepo.findByIdAndIsDeletedFalse(id)
                .orElseThrow(() -> new RuntimeException("Item not found: " + id));
        item.setIsDeleted(true);
        itemRepo.save(item);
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
        itemRepo.save(item);

        ItemScanLog log = ItemScanLog.builder()
                .item(item)
                .action("SCAN_OUT")
                .qtyChanged(change.negate())
                .holder(req.getHolder())
                .locationFrom(item.getLocation())
                .note(req.getNote())
                .build();
        scanLogRepo.save(log);
    }

    @Transactional(readOnly = true)
    public List<ItemScanLog> getScanLogs(Long itemId) {
        return scanLogRepo.findByItemIdOrderByScannedAtDesc(itemId);
    }

    // ── Helpers ───────────────────────────────────────────
    private void applyChanges(Item item, ItemDto dto) {
        if (dto.getItemCode() != null) item.setItemCode(dto.getItemCode());
        if (dto.getName() != null) item.setName(dto.getName());
        if (dto.getDescription() != null) item.setDescription(dto.getDescription());
        if (dto.getCategory() != null) item.setCategory(dto.getCategory());
        if (dto.getSupplierName() != null) item.setSupplierName(dto.getSupplierName());
        if (dto.getOrigin() != null) item.setOrigin(dto.getOrigin());
        if (dto.getPrice() != null) item.setPrice(dto.getPrice());
        if (dto.getCurrency() != null) item.setCurrency(dto.getCurrency());
        if (dto.getPriceUnit() != null) item.setPriceUnit(dto.getPriceUnit());
        if (dto.getMoqMcq() != null) item.setMoqMcq(dto.getMoqMcq());
        if (dto.getMoqMcqUnit() != null) item.setMoqMcqUnit(dto.getMoqMcqUnit());
        if (dto.getMcqSurcharge() != null) item.setMcqSurcharge(dto.getMcqSurcharge());
        if (dto.getMoqSurcharge() != null) item.setMoqSurcharge(dto.getMoqSurcharge());
        if (dto.getQuantity() != null) item.setQuantity(dto.getQuantity());
        if (dto.getLocation() != null) item.setLocation(dto.getLocation());
        if (dto.getMainImage() != null) item.setMainImage(dto.getMainImage());
        if (dto.getStickerImage() != null) item.setStickerImage(dto.getStickerImage());
        if (dto.getHolder() != null) item.setHolder(dto.getHolder());
        if (dto.getRemark() != null) item.setRemark(dto.getRemark());
    }

    private void saveExtensions(Item item, ItemDto dto) {
        if (dto.getFabric() != null) {
            ItemFabric f = fabricRepo.findByItemId(item.getId()).orElse(ItemFabric.builder().item(item).build());
            f.setStructure(dto.getFabric().getStructure());
            f.setFabricName(dto.getFabric().getFabricName());
            f.setComposition(dto.getFabric().getComposition());
            f.setCompositionDetail(dto.getFabric().getCompositionDetail());
            f.setFunction(dto.getFabric().getFunction());
            f.setWeightGsm(dto.getFabric().getWeightGsm());
            f.setCuttableWidth(dto.getFabric().getCuttableWidth());
            f.setColorName(dto.getFabric().getColorName());
            fabricRepo.save(f);
        }
        if (dto.getAccessory() != null) {
            ItemAccessory a = accessoryRepo.findById(item.getId()).orElse(ItemAccessory.builder().item(item).build());
            a.setSpecification(dto.getAccessory().getSpecification());
            a.setComposition(dto.getAccessory().getComposition());
            a.setDescription(dto.getAccessory().getDescription());
            a.setSize(dto.getAccessory().getSize());
            a.setColor(dto.getAccessory().getColor());
            a.setWeightGsm(dto.getAccessory().getWeightGsm());
            accessoryRepo.save(a);
        }
        if (dto.getPattern() != null) {
            ItemPattern p = patternRepo.findById(item.getId()).orElse(ItemPattern.builder().item(item).build());
            p.setStyleNo(dto.getPattern().getStyleNo());
            p.setSize(dto.getPattern().getSize());
            p.setLocation(dto.getPattern().getLocation());
            patternRepo.save(p);
        }
        if (dto.getProduct() != null) {
            ItemProduct p = productRepo.findById(item.getId()).orElse(ItemProduct.builder().item(item).build());
            p.setProjectName(dto.getProduct().getProjectName());
            p.setGarmentCategory(dto.getProduct().getGarmentCategory());
            p.setSportCategory(dto.getProduct().getSportCategory());
            p.setStyleNo(dto.getProduct().getStyleNo());
            p.setStyleName(dto.getProduct().getStyleName());
            p.setSampleStage(dto.getProduct().getSampleStage());
            p.setColor(dto.getProduct().getColor());
            p.setSize(dto.getProduct().getSize());
            p.setPatternMarker(dto.getProduct().getPatternMarker());
            p.setAllocation(dto.getProduct().getAllocation());
            p.setMainComposition(dto.getProduct().getMainComposition());
            p.setLiningComposition(dto.getProduct().getLiningComposition());
            p.setFobPrice(dto.getProduct().getFobPrice());
            productRepo.save(p);
        }
        if (dto.getCatalog() != null) {
            ItemCatalog c = catalogRepo.findById(item.getId()).orElse(ItemCatalog.builder().item(item).build());
            c.setCatalogCode(dto.getCatalog().getCatalogCode());
            c.setCategory(dto.getCatalog().getCategory());
            c.setDescription(dto.getCatalog().getDescription());
            catalogRepo.save(c);
        }
    }

    private ItemDto toDto(Item item) {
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
        dto.setQuantity(item.getQuantity());
        dto.setLocation(item.getLocation());
        dto.setHolder(item.getHolder());
        dto.setRemark(item.getRemark());
        dto.setIsDeleted(item.getIsDeleted());
        dto.setCreatedAt(item.getCreatedAt());
        dto.setUpdatedAt(item.getUpdatedAt());
        dto.setQrCode(item.getQrCode());

        fabricRepo.findByItemId(item.getId()).ifPresent(f -> {
            ItemDto.FabricDto fd = new ItemDto.FabricDto();
            fd.setStructure(f.getStructure());
            fd.setFabricName(f.getFabricName());
            fd.setComposition(f.getComposition());
            fd.setCompositionDetail(f.getCompositionDetail());
            fd.setFunction(f.getFunction());
            fd.setWeightGsm(f.getWeightGsm());
            fd.setCuttableWidth(f.getCuttableWidth());
            fd.setColorName(f.getColorName());
            dto.setFabric(fd);
        });

        accessoryRepo.findById(item.getId()).ifPresent(a -> {
            ItemDto.AccessoryDto ad = new ItemDto.AccessoryDto();
            ad.setSpecification(a.getSpecification());
            ad.setComposition(a.getComposition());
            ad.setDescription(a.getDescription());
            ad.setSize(a.getSize());
            ad.setColor(a.getColor());
            ad.setWeightGsm(a.getWeightGsm());
            dto.setAccessory(ad);
        });

        patternRepo.findById(item.getId()).ifPresent(p -> {
            ItemDto.PatternDto pd = new ItemDto.PatternDto();
            pd.setStyleNo(p.getStyleNo());
            pd.setSize(p.getSize());
            pd.setLocation(p.getLocation());
            dto.setPattern(pd);
        });

        productRepo.findById(item.getId()).ifPresent(p -> {
            ItemDto.ProductDto pd = new ItemDto.ProductDto();
            pd.setProjectName(p.getProjectName());
            pd.setGarmentCategory(p.getGarmentCategory());
            pd.setSportCategory(p.getSportCategory());
            pd.setStyleNo(p.getStyleNo());
            pd.setStyleName(p.getStyleName());
            pd.setSampleStage(p.getSampleStage());
            pd.setColor(p.getColor());
            pd.setSize(p.getSize());
            pd.setPatternMarker(p.getPatternMarker());
            pd.setAllocation(p.getAllocation());
            pd.setMainComposition(p.getMainComposition());
            pd.setLiningComposition(p.getLiningComposition());
            pd.setFobPrice(p.getFobPrice());
            dto.setProduct(pd);
        });

        catalogRepo.findById(item.getId()).ifPresent(c -> {
            ItemDto.CatalogDto cd = new ItemDto.CatalogDto();
            cd.setCatalogCode(c.getCatalogCode());
            cd.setCategory(c.getCategory());
            cd.setDescription(c.getDescription());
            dto.setCatalog(cd);
        });

        return dto;
    }

    private String nullIfBlank(String s) {
        return (s == null || s.isBlank()) ? null : s;
    }
}
