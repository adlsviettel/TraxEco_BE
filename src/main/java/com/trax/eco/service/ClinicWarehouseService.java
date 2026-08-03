package com.trax.eco.service;

import com.trax.eco.dto.ClinicWarehouseStockDTO;
import com.trax.eco.entity.ClinicMedicine;
import com.trax.eco.entity.ClinicStockImport;
import com.trax.eco.entity.ClinicSupplier;
import com.trax.eco.entity.ClinicWarehouse;
import com.trax.eco.repository.ClinicMedicineRepository;
import com.trax.eco.repository.ClinicStockImportRepository;
import com.trax.eco.repository.ClinicSupplierRepository;
import com.trax.eco.repository.ClinicWarehouseRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class ClinicWarehouseService {

    @Autowired
    private ClinicSupplierRepository supplierRepository;

    @Autowired
    private ClinicStockImportRepository stockImportRepository;

    @Autowired
    private ClinicWarehouseRepository warehouseRepository;

    @Autowired
    private ClinicMedicineRepository medicineRepository;

    public List<ClinicSupplier> getAllSuppliers() {
        return supplierRepository.findAll();
    }

    public List<ClinicWarehouseStockDTO> getMainStock() {
        return mapToStockDTOList(warehouseRepository.findByFactory("MAIN"));
    }

    public List<ClinicWarehouseStockDTO> getFactoryStock() {
        return mapToStockDTOList(warehouseRepository.findFactoryStock());
    }

    private List<ClinicWarehouseStockDTO> mapToStockDTOList(List<ClinicWarehouse> stocks) {
        if (stocks == null) {
            return java.util.Collections.emptyList();
        }

        Map<Integer, String> medicineMap = medicineRepository.findAll().stream()
                .filter(m -> m.getMedicineId() != null)
                .collect(Collectors.toMap(
                        ClinicMedicine::getMedicineId,
                        m -> m.getMedicineName() != null ? m.getMedicineName() : "",
                        (existing, replacement) -> existing
                ));

        return stocks.stream().map(wh -> {
            ClinicWarehouseStockDTO dto = new ClinicWarehouseStockDTO();
            dto.setStockId(wh.getStockId());
            dto.setMedicineId(wh.getMedicineId());
            dto.setFactory(wh.getFactory());
            dto.setQuantity(wh.getQuantity());
            dto.setUnitPrice(wh.getUnitPrice());
            dto.setMfgDate(wh.getMfgDate());
            dto.setExpDate(wh.getExpDate());

            if (wh.getMedicineId() != null) {
                dto.setMedicineName(medicineMap.getOrDefault(wh.getMedicineId(), "Thuốc ID " + wh.getMedicineId()));
            } else {
                dto.setMedicineName("Unknown");
            }
            return dto;
        }).collect(Collectors.toList());
    }

    @Transactional
    public void deleteFactoryLot(Integer stockId) {
        ClinicWarehouse lot = warehouseRepository.findById(stockId)
                .orElseThrow(() -> new RuntimeException("Factory lot not found with ID: " + stockId));

        // Hoàn trả số lượng về MAIN kho tổng
        List<ClinicWarehouse> mainStock = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(lot.getMedicineId(), "MAIN");
        if (!mainStock.isEmpty()) {
            ClinicWarehouse firstLot = mainStock.get(0);
            firstLot.setQuantity(firstLot.getQuantity() + lot.getQuantity());
            warehouseRepository.save(firstLot);
        } else {
            ClinicWarehouse mainLot = new ClinicWarehouse();
            mainLot.setMedicineId(lot.getMedicineId());
            mainLot.setFactory("MAIN");
            mainLot.setQuantity(lot.getQuantity());
            mainLot.setUnitPrice(lot.getUnitPrice());
            mainLot.setMfgDate(lot.getMfgDate());
            mainLot.setExpDate(lot.getExpDate());
            warehouseRepository.save(mainLot);
        }

        // Xóa dòng stock ở phân xưởng
        warehouseRepository.delete(lot);
    }

    public List<ClinicStockImport> getImports() {
        return stockImportRepository.findAllByOrderByImportDateDesc();
    }

    @Transactional
    public ClinicStockImport importMedicine(ClinicStockImport stockImport, String userId) {
        if (stockImport.getMedicineId() == null) {
            throw new RuntimeException("Medicine ID is required for import");
        }
        if (stockImport.getQuantity() == null || stockImport.getQuantity() <= 0) {
            throw new RuntimeException("Quantity must be greater than 0");
        }

        // 1. Populate metadata
        stockImport.setFactory("MAIN");
        stockImport.setImportDate(new Date());
        stockImport.setCreatedBy(userId);
        stockImport.setCreatedDate(new Date());

        // 2. Save import log
        ClinicStockImport savedImport = stockImportRepository.save(stockImport);

        // 3. Update stock in MAIN
        List<ClinicWarehouse> existingStock = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(
                stockImport.getMedicineId(), "MAIN"
        );

        Integer unitPrice = stockImport.getBuyPrice() != null ? stockImport.getBuyPrice().intValue() : 0;
        ClinicWarehouse targetWarehouse = null;

        for (ClinicWarehouse wh : existingStock) {
            boolean expMatch = Objects.equals(wh.getExpDate(), stockImport.getExpDate());
            boolean mfgMatch = Objects.equals(wh.getMfgDate(), stockImport.getMfgDate());
            boolean priceMatch = Objects.equals(wh.getUnitPrice(), unitPrice);

            if (expMatch && mfgMatch && priceMatch) {
                targetWarehouse = wh;
                break;
            }
        }

        if (targetWarehouse != null) {
            targetWarehouse.setQuantity(targetWarehouse.getQuantity() + stockImport.getQuantity());
            warehouseRepository.save(targetWarehouse);
        } else {
            targetWarehouse = new ClinicWarehouse();
            targetWarehouse.setMedicineId(stockImport.getMedicineId());
            targetWarehouse.setFactory("MAIN");
            targetWarehouse.setQuantity(stockImport.getQuantity());
            targetWarehouse.setUnitPrice(unitPrice);
            targetWarehouse.setMfgDate(stockImport.getMfgDate());
            targetWarehouse.setExpDate(stockImport.getExpDate());
            warehouseRepository.save(targetWarehouse);
        }

        return savedImport;
    }

    @Transactional
    public void transferMedicine(Integer medicineId, String toFactory, Integer quantity, String userId) {
        if (medicineId == null) {
            throw new RuntimeException("Medicine ID is required");
        }
        if (toFactory == null || toFactory.trim().isEmpty()) {
            throw new RuntimeException("Destination factory is required");
        }
        if (quantity == null || quantity <= 0) {
            throw new RuntimeException("Quantity must be greater than 0");
        }

        // Get main warehouse stock
        List<ClinicWarehouse> mainStock = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medicineId, "MAIN");
        int totalAvailable = mainStock.stream().mapToInt(wh -> wh.getQuantity() != null ? wh.getQuantity() : 0).sum();

        if (totalAvailable < quantity) {
            throw new RuntimeException("Insufficient stock in MAIN warehouse. Available: " + totalAvailable + ", Requested: " + quantity);
        }

        int remainingToDeduct = quantity;
        for (ClinicWarehouse mainWh : mainStock) {
            if (remainingToDeduct <= 0) break;

            int available = mainWh.getQuantity() != null ? mainWh.getQuantity() : 0;
            if (available > 0) {
                int deduct = Math.min(available, remainingToDeduct);
                mainWh.setQuantity(available - deduct);
                warehouseRepository.save(mainWh);

                // Add to destination factory
                addToFactoryStock(medicineId, toFactory, deduct, mainWh.getMfgDate(), mainWh.getExpDate(), mainWh.getUnitPrice());

                remainingToDeduct -= deduct;
            }
        }
    }

    private void addToFactoryStock(Integer medicineId, String factory, int qty, Date mfgDate, Date expDate, Integer unitPrice) {
        List<ClinicWarehouse> destStock = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medicineId, factory);
        ClinicWarehouse target = null;
        for (ClinicWarehouse wh : destStock) {
            boolean expMatch = Objects.equals(wh.getExpDate(), expDate);
            boolean mfgMatch = Objects.equals(wh.getMfgDate(), mfgDate);
            boolean priceMatch = Objects.equals(wh.getUnitPrice(), unitPrice);
            if (expMatch && mfgMatch && priceMatch) {
                target = wh;
                break;
            }
        }

        if (target != null) {
            target.setQuantity((target.getQuantity() != null ? target.getQuantity() : 0) + qty);
            warehouseRepository.save(target);
        } else {
            target = new ClinicWarehouse();
            target.setMedicineId(medicineId);
            target.setFactory(factory);
            target.setQuantity(qty);
            target.setUnitPrice(unitPrice);
            target.setMfgDate(mfgDate);
            target.setExpDate(expDate);
            warehouseRepository.save(target);
        }
    }

    @Transactional
    public void deleteImport(Integer importId) {
        ClinicStockImport stockImport = stockImportRepository.findById(importId)
                .orElseThrow(() -> new RuntimeException("Import record not found with ID: " + importId));

        Integer medicineId = stockImport.getMedicineId();
        Integer quantityToRevert = stockImport.getQuantity();
        Integer unitPrice = stockImport.getBuyPrice() != null ? stockImport.getBuyPrice().intValue() : 0;

        // Verify total stock in MAIN is sufficient to revert
        List<ClinicWarehouse> mainStock = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medicineId, "MAIN");
        int totalAvailable = mainStock.stream().mapToInt(wh -> wh.getQuantity() != null ? wh.getQuantity() : 0).sum();

        if (totalAvailable < quantityToRevert) {
            throw new RuntimeException("Cannot delete import. Insufficient stock in MAIN to revert. Available: " + totalAvailable + ", Required: " + quantityToRevert);
        }

        // Deduct from matching batch first, then others
        int remainingToDeduct = quantityToRevert;

        // Try exact match first
        for (ClinicWarehouse wh : mainStock) {
            boolean expMatch = Objects.equals(wh.getExpDate(), stockImport.getExpDate());
            boolean mfgMatch = Objects.equals(wh.getMfgDate(), stockImport.getMfgDate());
            boolean priceMatch = Objects.equals(wh.getUnitPrice(), unitPrice);

            if (expMatch && mfgMatch && priceMatch) {
                int available = wh.getQuantity() != null ? wh.getQuantity() : 0;
                int deduct = Math.min(available, remainingToDeduct);
                wh.setQuantity(available - deduct);
                warehouseRepository.save(wh);
                remainingToDeduct -= deduct;
                if (remainingToDeduct <= 0) break;
            }
        }

        // Deduct from other batches if needed
        if (remainingToDeduct > 0) {
            for (ClinicWarehouse wh : mainStock) {
                int available = wh.getQuantity() != null ? wh.getQuantity() : 0;
                if (available > 0) {
                    int deduct = Math.min(available, remainingToDeduct);
                    wh.setQuantity(available - deduct);
                    warehouseRepository.save(wh);
                    remainingToDeduct -= deduct;
                    if (remainingToDeduct <= 0) break;
                }
            }
        }

        // Delete the import record
        stockImportRepository.delete(stockImport);
    }

    @Transactional
    public void deleteStock(Integer stockId) {
        if (!warehouseRepository.existsById(stockId)) {
            throw new RuntimeException("Stock record not found with ID: " + stockId);
        }
        warehouseRepository.deleteById(stockId);
    }
}
