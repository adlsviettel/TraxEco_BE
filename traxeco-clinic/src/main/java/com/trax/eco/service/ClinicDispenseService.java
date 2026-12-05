package com.trax.eco.service;

import com.trax.eco.dto.*;
import com.trax.eco.entity.*;
import com.trax.eco.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;

@Service
public class ClinicDispenseService {

    @Autowired
    private ClinicMedicineRepository medicineRepository;
    
    @Autowired
    private ClinicWarehouseRepository warehouseRepository;
    
    @Autowired
    private ClinicSickRepository sickRepository;
    
    @Autowired
    private ClinicMedicineGroupRepository medicineGroupRepository;
    
    @Autowired
    private ClinicHistoryRepository historyRepository;
    
    @Autowired
    private ClinicHistoryMedRepository historyMedRepository;
    
    @Autowired
    private ClinicEmployeeRepository employeeRepository;

    public ClinicEmployee searchEmployee(String id) {
        return employeeRepository.findByCode(id)
            .orElseGet(() -> employeeRepository.findByGlobalId(id).orElse(null));
    }

    public List<ClinicSick> getAllSickness() {
        return sickRepository.findAllByOrderByDiseaseNameAsc().stream().filter(s -> !Boolean.FALSE.equals(s.getIsActive())).collect(Collectors.toList());
    }
    
    public List<ClinicMedicineGroup> getAllMedicineGroups() {
        return medicineGroupRepository.findAllByOrderByGroupNameAsc().stream().filter(g -> !Boolean.FALSE.equals(g.getIsActive())).collect(Collectors.toList());
    }

    public List<ClinicMedicineDTO> getMedicinesWithBalance(String factory) {
        List<ClinicMedicine> medicines = medicineRepository.findAllByOrderByMedicineNameAsc().stream().filter(m -> !Boolean.FALSE.equals(m.getIsActive())).collect(Collectors.toList());
        
        // Optimize: Lấy tất cả tồn kho của xưởng gộp nhóm theo medicine_id trong 1 câu query duy nhất
        List<Object[]> rawBalances = warehouseRepository.getBalancesGroupByMedicine(factory);
        java.util.Map<Integer, Integer> balanceMap = new java.util.HashMap<>();
        for (Object[] row : rawBalances) {
            if (row[0] != null) {
                Integer medId = ((Number) row[0]).intValue();
                Integer totalQty = row[1] != null ? ((Number) row[1]).intValue() : 0;
                balanceMap.put(medId, totalQty);
            }
        }

        return medicines.stream().map(med -> {
            ClinicMedicineDTO dto = new ClinicMedicineDTO();
            dto.setIdMed(med.getMedicineId() != null ? String.valueOf(med.getMedicineId()) : null);
            dto.setNameMed(med.getMedicineName());
            dto.setIdGroup(med.getGroupId() != null ? String.valueOf(med.getGroupId()) : null);
            dto.setUnit(med.getUnit());
            dto.setPackageType(med.getPackageType());
            
            // Tra cứu tồn kho trực tiếp từ Map (O(1) thay vì O(N))
            int balance = balanceMap.getOrDefault(med.getMedicineId(), 0);
                
            dto.setBalance(balance);
            return dto;
        }).collect(Collectors.toList());
    }

    private String normalizeFactory(String factory) {
        if (factory == null) return "";
        return factory.replace("Xưởng ", "").replace("Xưởng", "").trim();
    }

    private void deductStockFefo(Integer medId, String factory, int qtyToDeduct) {
        if (qtyToDeduct <= 0) {
            throw new RuntimeException("Số lượng phát thuốc phải lớn hơn 0 (Mã thuốc: " + medId + ")");
        }
        List<ClinicWarehouse> whList = warehouseRepository.findBatchesForDeductionFefo(medId, factory);
        if (whList.isEmpty()) {
            throw new RuntimeException("Thuốc không có tồn kho tại xưởng " + factory + " (Mã thuốc: " + medId + ")");
        }

        int remainingToDeduct = qtyToDeduct;
        for (ClinicWarehouse wh : whList) {
            if (remainingToDeduct <= 0) break;
            int availableInBatch = wh.getQuantity() != null ? wh.getQuantity() : 0;
            if (availableInBatch > 0) {
                int deductAmount = Math.min(availableInBatch, remainingToDeduct);
                wh.setQuantity(availableInBatch - deductAmount);
                warehouseRepository.save(wh);
                remainingToDeduct -= deductAmount;
            }
        }

        if (remainingToDeduct > 0) {
            throw new RuntimeException("Không đủ tồn kho tại xưởng " + factory + " cho thuốc ID " + medId + " (thiếu " + remainingToDeduct + ")");
        }
    }

    private void rollbackStock(Integer medId, String factory, int qtyToRestore) {
        if (qtyToRestore <= 0 || medId == null) return;
        String cleanFactory = normalizeFactory(factory);
        if (cleanFactory.isEmpty()) return;

        List<ClinicWarehouse> whList = warehouseRepository.findBatchesForRollback(medId, cleanFactory);
        if (!whList.isEmpty()) {
            ClinicWarehouse latestBatch = whList.get(0);
            latestBatch.setQuantity((latestBatch.getQuantity() != null ? latestBatch.getQuantity() : 0) + qtyToRestore);
            warehouseRepository.save(latestBatch);
        } else {
            ClinicWarehouse newStock = new ClinicWarehouse();
            newStock.setMedicineId(medId);
            newStock.setFactory(cleanFactory);
            newStock.setQuantity(qtyToRestore);
            newStock.setUnitPrice(0);
            newStock.setMfgDate(new Date());
            newStock.setExpDate(new Date(System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000));
            warehouseRepository.save(newStock);
        }
    }

    @Transactional
    public void submitDispense(ClinicDispenseRequest request, String createdBy) {
        String factory = normalizeFactory(request.getFactory());
        if (factory.isEmpty()) {
            throw new RuntimeException("Vui lòng chọn nhà xưởng để trừ tồn kho!");
        }
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new RuntimeException("Danh sách thuốc cấp phát không được để trống!");
        }

        // 1. Generate Code
        String type = request.getType() != null ? request.getType() : "MED";
        String empCode = request.getEmployeeCode() != null ? request.getEmployeeCode() : "N/A";
        String code = type + "_" + empCode + "_" + System.currentTimeMillis();
        
        // 2. Insert Header
        ClinicHistory history = new ClinicHistory();
        history.setVisitCode(code);
        history.setVisitType(type);
        history.setEmployeeCode(empCode);
        if (request.getIdSick() != null && !request.getIdSick().trim().isEmpty()) {
            try {
                history.setDiseaseId(Integer.parseInt(request.getIdSick()));
            } catch (NumberFormatException e) {
                // Ignore or handle
            }
        }
        history.setFactory(factory);
        history.setCreatedBy(createdBy);
        history.setVisitDate(new Date());
        history.setRemark("NO_" + (System.currentTimeMillis() % 100000));
        history = historyRepository.save(history);
        
        Integer visitId = history.getVisitId();
        
        // 3. Process Details and Deduct Inventory (FEFO + PESSIMISTIC_WRITE lock)
        for (ClinicDispenseDetailRequest item : request.getItems()) {
            Integer medId = null;
            if (item.getIdMed() != null && !item.getIdMed().trim().isEmpty()) {
                try {
                    medId = Integer.parseInt(item.getIdMed().trim());
                } catch (NumberFormatException e) {
                    throw new RuntimeException("Invalid medicine ID format: " + item.getIdMed());
                }
            }
            if (medId == null) {
                throw new RuntimeException("Medicine ID cannot be null");
            }
            int qty = item.getQty() != null ? item.getQty() : 0;
            if (qty <= 0) {
                throw new RuntimeException("Số lượng phát thuốc phải lớn hơn 0 (Mã thuốc: " + medId + ")");
            }

            // Deduct inventory first (locks rows and validates balance)
            deductStockFefo(medId, factory, qty);

            // Save detail
            ClinicHistoryMed detail = new ClinicHistoryMed();
            detail.setVisitId(visitId);
            detail.setMedicineId(medId);
            detail.setQuantity(qty);
            detail.setFactory(factory);
            detail.setCreatedDate(new Date());
            historyMedRepository.save(detail);
        }
    }

    public List<ClinicDispenseHistoryDTO> getHistory(String factory, int limit) {
        return getHistory(factory, limit, null);
    }

    public List<ClinicDispenseHistoryDTO> getHistory(String factory, int limit, String employeeCode) {
        // Paging at the DB level (was: load entire factory history, then subList)
        int safeLimit = Math.min(Math.max(limit, 1), 1000);
        org.springframework.data.domain.Pageable page = org.springframework.data.domain.PageRequest.of(0, safeLimit);
        List<ClinicHistory> list;
        if (employeeCode != null && !employeeCode.trim().isEmpty()) {
            list = historyRepository.findByEmployeeCodeOrderByVisitDateDesc(employeeCode.trim(), page);
        } else {
            list = historyRepository.findByFactoryOrderByVisitDateDesc(factory, page);
        }

        if (list.isEmpty()) {
            return new java.util.ArrayList<>();
        }

        // Tối ưu: gom tất cả ID cần thiết để nạp bulk O(1)
        List<Integer> visitIds = list.stream().map(ClinicHistory::getVisitId).collect(Collectors.toList());
        List<String> empCodes = list.stream().map(ClinicHistory::getEmployeeCode).filter(c -> c != null && !c.equals("N/A") && !c.equals("CABIN")).distinct().collect(Collectors.toList());
        List<Integer> diseaseIds = list.stream().map(ClinicHistory::getDiseaseId).filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());

        // Bulk load nhân viên
        java.util.Map<String, String> empNameMap = new java.util.HashMap<>();
        if (!empCodes.isEmpty()) {
            List<ClinicEmployee> employees = employeeRepository.findAllById(empCodes);
            employees.forEach(e -> empNameMap.put(e.getGlobalId(), e.getFullname()));
        }

        // Bulk load bệnh lý
        java.util.Map<Integer, String> diseaseNameMap = new java.util.HashMap<>();
        if (!diseaseIds.isEmpty()) {
            List<ClinicSick> sicknesses = sickRepository.findAllById(diseaseIds);
            sicknesses.forEach(s -> diseaseNameMap.put(s.getDiseaseId(), s.getDiseaseName()));
        }

        // Bulk load chi tiết thuốc chỉ cho các visitIds cần thiết (WHERE visit_id IN ...)
        List<ClinicHistoryMed> allMeds = historyMedRepository.findByVisitIdIn(visitIds);
        
        java.util.Map<Integer, List<ClinicHistoryMed>> visitMedMap = allMeds.stream()
                .collect(Collectors.groupingBy(ClinicHistoryMed::getVisitId));

        // Bulk load thông tin thuốc
        List<Integer> medIds = allMeds.stream().map(ClinicHistoryMed::getMedicineId).filter(java.util.Objects::nonNull).distinct().collect(Collectors.toList());
        java.util.Map<Integer, String> medNameMap = new java.util.HashMap<>();
        if (!medIds.isEmpty()) {
            List<ClinicMedicine> medicines = medicineRepository.findAllById(medIds);
            medicines.forEach(m -> medNameMap.put(m.getMedicineId(), m.getMedicineName()));
        }

        return list.stream().map(h -> {
            ClinicDispenseHistoryDTO dto = new ClinicDispenseHistoryDTO();
            dto.setCode(h.getVisitCode());
            dto.setType(h.getVisitType());
            dto.setEmployeeCode(h.getEmployeeCode());
            dto.setSysCreateDate(h.getVisitDate());
            dto.setCreatedBy(h.getCreatedBy());
            dto.setFactory(h.getFactory());
            dto.setIdSick(h.getDiseaseId() != null ? String.valueOf(h.getDiseaseId()) : null);
            
            // Map tên nhân viên & bệnh lý cực nhanh từ bộ nhớ
            if (h.getEmployeeCode() != null) {
                dto.setEmployeeName(empNameMap.get(h.getEmployeeCode()));
            }
            if (h.getDiseaseId() != null) {
                dto.setSicknessName(diseaseNameMap.get(h.getDiseaseId()));
            }
            
            // Lấy thuốc phát tương ứng cực nhanh
            List<ClinicHistoryMed> meds = visitMedMap.getOrDefault(h.getVisitId(), new java.util.ArrayList<>());
            List<ClinicDispenseHistoryDTO.MedicineDetail> medDetails = meds.stream().map(m -> {
                ClinicDispenseHistoryDTO.MedicineDetail md = new ClinicDispenseHistoryDTO.MedicineDetail();
                md.setIdMed(m.getMedicineId() != null ? String.valueOf(m.getMedicineId()) : null);
                md.setQty(m.getQuantity());
                if (m.getMedicineId() != null) {
                    md.setNameMed(medNameMap.get(m.getMedicineId()));
                }
                return md;
            }).collect(Collectors.toList());
            
            dto.setMedicines(medDetails);
            return dto;
        }).collect(Collectors.toList());
    }

    @Transactional
    public void deleteDispense(String visitCode, String modifiedBy) {
        ClinicHistory history = historyRepository.findByVisitCode(visitCode)
                .orElseThrow(() -> new RuntimeException("Dispense record not found: " + visitCode));

        List<ClinicHistoryMed> items = historyMedRepository.findByVisitId(history.getVisitId());
        for (ClinicHistoryMed item : items) {
            Integer medId = item.getMedicineId();
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            String factory = item.getFactory() != null ? item.getFactory() : history.getFactory();
            rollbackStock(medId, factory, qty);
        }

        historyMedRepository.deleteAll(items);
        historyRepository.delete(history);
    }

    @Transactional
    public void editDispense(String visitCode, ClinicDispenseRequest request, String modifiedBy) {
        if (request.getItems() == null || request.getItems().isEmpty()) {
            throw new RuntimeException("Danh sách thuốc cấp phát không được để trống!");
        }

        ClinicHistory history = historyRepository.findByVisitCode(visitCode)
                .orElseThrow(() -> new RuntimeException("Dispense record not found: " + visitCode));

        // 1. Rollback old items stock
        List<ClinicHistoryMed> oldItems = historyMedRepository.findByVisitId(history.getVisitId());
        for (ClinicHistoryMed item : oldItems) {
            Integer medId = item.getMedicineId();
            int qty = item.getQuantity() != null ? item.getQuantity() : 0;
            String factory = item.getFactory() != null ? item.getFactory() : history.getFactory();
            rollbackStock(medId, factory, qty);
        }

        // 2. Delete old details
        historyMedRepository.deleteAll(oldItems);

        // 3. Update header fields
        String type = request.getType() != null ? request.getType() : history.getVisitType();
        String empCode = request.getEmployeeCode() != null ? request.getEmployeeCode() : history.getEmployeeCode();
        history.setVisitType(type);
        history.setEmployeeCode(empCode);
        if (request.getIdSick() != null && !request.getIdSick().trim().isEmpty()) {
            try {
                history.setDiseaseId(Integer.parseInt(request.getIdSick()));
            } catch (NumberFormatException e) {
                // Keep original or ignore
            }
        } else {
            history.setDiseaseId(null);
        }
        String cleanReqFac = normalizeFactory(request.getFactory());
        if (!cleanReqFac.isEmpty()) {
            history.setFactory(cleanReqFac);
        }
        history.setCreatedBy(modifiedBy);
        historyRepository.save(history);

        // 4. Save new details and deduct inventory (FEFO + PESSIMISTIC_WRITE lock)
        Integer visitId = history.getVisitId();
        String currentFactory = normalizeFactory(history.getFactory());
        if (currentFactory.isEmpty()) {
            throw new RuntimeException("Nhà xưởng không hợp lệ!");
        }
        for (ClinicDispenseDetailRequest item : request.getItems()) {
            Integer medId = null;
            if (item.getIdMed() != null && !item.getIdMed().trim().isEmpty()) {
                try {
                    medId = Integer.parseInt(item.getIdMed().trim());
                } catch (NumberFormatException e) {
                    throw new RuntimeException("Invalid medicine ID format: " + item.getIdMed());
                }
            }
            if (medId == null) {
                throw new RuntimeException("Medicine ID cannot be null");
            }
            int qty = item.getQty() != null ? item.getQty() : 0;
            if (qty <= 0) {
                throw new RuntimeException("Số lượng phát thuốc phải lớn hơn 0 (Mã thuốc: " + medId + ")");
            }

            // Deduct inventory (FEFO + row lock)
            deductStockFefo(medId, currentFactory, qty);

            // Save detail
            ClinicHistoryMed detail = new ClinicHistoryMed();
            detail.setVisitId(visitId);
            detail.setMedicineId(medId);
            detail.setQuantity(qty);
            detail.setFactory(currentFactory);
            detail.setCreatedDate(new Date());
            historyMedRepository.save(detail);
        }
    }
}
