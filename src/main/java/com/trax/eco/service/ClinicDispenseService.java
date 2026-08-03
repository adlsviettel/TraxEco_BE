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
        return sickRepository.findAllByOrderByDiseaseNameAsc();
    }
    
    public List<ClinicMedicineGroup> getAllMedicineGroups() {
        return medicineGroupRepository.findAllByOrderByGroupNameAsc();
    }

    public List<ClinicMedicineDTO> getMedicinesWithBalance(String factory) {
        List<ClinicMedicine> medicines = medicineRepository.findAllByOrderByMedicineNameAsc();
        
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

    @Transactional
    public void submitDispense(ClinicDispenseRequest request, String createdBy) {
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
        history.setFactory(request.getFactory());
        history.setCreatedBy(createdBy);
        history.setVisitDate(new Date());
        history.setRemark("NO_" + (System.currentTimeMillis() % 100000));
        history = historyRepository.save(history);
        
        Integer visitId = history.getVisitId();
        
        // 3. Process Details and Deduct Inventory
        for (ClinicDispenseDetailRequest item : request.getItems()) {
            Integer medId = null;
            if (item.getIdMed() != null && !item.getIdMed().trim().isEmpty()) {
                try {
                    medId = Integer.parseInt(item.getIdMed());
                } catch (NumberFormatException e) {
                    throw new RuntimeException("Invalid medicine ID format: " + item.getIdMed());
                }
            }
            if (medId == null) {
                throw new RuntimeException("Medicine ID cannot be null");
            }

            // Save detail
            ClinicHistoryMed detail = new ClinicHistoryMed();
            detail.setVisitId(visitId);
            detail.setMedicineId(medId);
            detail.setQuantity(item.getQty());
            detail.setFactory(request.getFactory());
            detail.setCreatedDate(new Date());
            historyMedRepository.save(detail);
            
            // Deduct inventory from batches sequentially (FIFO)
            List<ClinicWarehouse> whList = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medId, request.getFactory());
            if (whList.isEmpty()) {
                throw new RuntimeException("Medicine not found in factory warehouse: " + item.getIdMed());
            }
            
            int remainingToDeduct = item.getQty() != null ? item.getQty() : 0;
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
                throw new RuntimeException("Not enough balance for medicine: " + item.getIdMed() + ". Missing: " + remainingToDeduct);
            }
        }
    }

    public List<ClinicDispenseHistoryDTO> getHistory(String factory, int limit) {
        return getHistory(factory, limit, null);
    }

    public List<ClinicDispenseHistoryDTO> getHistory(String factory, int limit, String employeeCode) {
        List<ClinicHistory> list;
        if (employeeCode != null && !employeeCode.trim().isEmpty()) {
            list = historyRepository.findByEmployeeCodeOrderByVisitDateDesc(employeeCode);
        } else {
            list = historyRepository.findByFactoryOrderByVisitDateDesc(factory);
        }
        if (list.size() > limit) list = list.subList(0, limit);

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

        // Bulk load chi tiết thuốc phát cho tất cả visitIds cùng một lúc
        List<ClinicHistoryMed> allMeds = historyMedRepository.findAll().stream()
                .filter(m -> m.getVisitId() != null && visitIds.contains(m.getVisitId()))
                .collect(Collectors.toList());
        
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
            Integer qty = item.getQuantity() != null ? item.getQuantity() : 0;
            String factory = item.getFactory() != null ? item.getFactory() : history.getFactory();
            if (qty > 0 && medId != null) {
                List<ClinicWarehouse> whList = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medId, factory);
                if (!whList.isEmpty()) {
                    ClinicWarehouse oldestBatch = whList.get(0);
                    oldestBatch.setQuantity((oldestBatch.getQuantity() != null ? oldestBatch.getQuantity() : 0) + qty);
                    warehouseRepository.save(oldestBatch);
                } else {
                    ClinicWarehouse newStock = new ClinicWarehouse();
                    newStock.setMedicineId(medId);
                    newStock.setFactory(factory);
                    newStock.setQuantity(qty);
                    newStock.setUnitPrice(0);
                    newStock.setMfgDate(new Date());
                    newStock.setExpDate(new Date(System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000));
                    warehouseRepository.save(newStock);
                }
            }
        }

        historyMedRepository.deleteAll(items);
        historyRepository.delete(history);
    }

    @Transactional
    public void editDispense(String visitCode, ClinicDispenseRequest request, String modifiedBy) {
        ClinicHistory history = historyRepository.findByVisitCode(visitCode)
                .orElseThrow(() -> new RuntimeException("Dispense record not found: " + visitCode));

        // 1. Rollback old items stock
        List<ClinicHistoryMed> oldItems = historyMedRepository.findByVisitId(history.getVisitId());
        for (ClinicHistoryMed item : oldItems) {
            Integer medId = item.getMedicineId();
            Integer qty = item.getQuantity() != null ? item.getQuantity() : 0;
            String factory = item.getFactory() != null ? item.getFactory() : history.getFactory();
            if (qty > 0 && medId != null) {
                List<ClinicWarehouse> whList = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medId, factory);
                if (!whList.isEmpty()) {
                    ClinicWarehouse oldestBatch = whList.get(0);
                    oldestBatch.setQuantity((oldestBatch.getQuantity() != null ? oldestBatch.getQuantity() : 0) + qty);
                    warehouseRepository.save(oldestBatch);
                } else {
                    ClinicWarehouse newStock = new ClinicWarehouse();
                    newStock.setMedicineId(medId);
                    newStock.setFactory(factory);
                    newStock.setQuantity(qty);
                    newStock.setUnitPrice(0);
                    newStock.setMfgDate(new Date());
                    newStock.setExpDate(new Date(System.currentTimeMillis() + 365L * 24 * 60 * 60 * 1000));
                    warehouseRepository.save(newStock);
                }
            }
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
                // Keep original or set null? Usually, keep original or ignore.
            }
        } else {
            history.setDiseaseId(null);
        }
        if (request.getFactory() != null) {
            history.setFactory(request.getFactory());
        }
        history.setCreatedBy(modifiedBy);
        historyRepository.save(history);

        // 4. Save new details and deduct inventory (FIFO)
        Integer visitId = history.getVisitId();
        String currentFactory = history.getFactory();
        for (ClinicDispenseDetailRequest item : request.getItems()) {
            Integer medId = null;
            if (item.getIdMed() != null && !item.getIdMed().trim().isEmpty()) {
                try {
                    medId = Integer.parseInt(item.getIdMed());
                } catch (NumberFormatException e) {
                    throw new RuntimeException("Invalid medicine ID format: " + item.getIdMed());
                }
            }
            if (medId == null) {
                throw new RuntimeException("Medicine ID cannot be null");
            }

            // Save detail
            ClinicHistoryMed detail = new ClinicHistoryMed();
            detail.setVisitId(visitId);
            detail.setMedicineId(medId);
            detail.setQuantity(item.getQty());
            detail.setFactory(currentFactory);
            detail.setCreatedDate(new Date());
            historyMedRepository.save(detail);
            
            // Deduct inventory from batches sequentially (FIFO)
            List<ClinicWarehouse> whList = warehouseRepository.findByMedicineIdAndFactoryOrderByStockIdAsc(medId, currentFactory);
            if (whList.isEmpty()) {
                throw new RuntimeException("Medicine not found in factory warehouse: " + item.getIdMed());
            }
            
            int remainingToDeduct = item.getQty() != null ? item.getQty() : 0;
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
                throw new RuntimeException("Not enough balance for medicine: " + item.getIdMed() + ". Missing: " + remainingToDeduct);
            }
        }
    }
}
