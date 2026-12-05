package com.trax.eco.service;

import com.trax.eco.entity.ClinicBed;
import com.trax.eco.entity.ClinicBedHistory;
import com.trax.eco.repository.ClinicBedRepository;
import com.trax.eco.repository.ClinicBedHistoryRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

@Service
public class ClinicBedService {

    @Autowired
    private ClinicBedRepository bedRepository;

    @Autowired
    private ClinicBedHistoryRepository historyRepository;

    @PostConstruct
    @Transactional
    public void initBedsData() {
        if (bedRepository.count() == 0) {
            List<String> bedCodes = new ArrayList<>();
            // F1-01 -> F1-04
            for (int i = 1; i <= 4; i++) {
                bedCodes.add(String.format("F1-%02d", i));
            }
            // F2-01 -> F2-06
            for (int i = 1; i <= 6; i++) {
                bedCodes.add(String.format("F2-%02d", i));
            }
            // F3-01 -> F3-02
            for (int i = 1; i <= 2; i++) {
                bedCodes.add(String.format("F3-%02d", i));
            }
            // CT-01 -> CT-03
            for (int i = 1; i <= 3; i++) {
                bedCodes.add(String.format("CT-%02d", i));
            }

            for (String code : bedCodes) {
                ClinicBed bed = new ClinicBed();
                bed.setBedCode(code);
                bed.setBedName("Giường " + code);
                bed.setIsOccupied(false);
                bed.setFactory(code.split("-")[0]);
                bedRepository.save(bed);
            }
            System.out.println("Initialized clinic_beds data successfully!");
        }
    }

    public List<ClinicBed> getAllBeds() {
        return bedRepository.findAll();
    }

    @Transactional
    public ClinicBed admitPatient(Integer bedId, String employeeCode, String employeeName, String sickness, String factory) {
        ClinicBed bed = bedRepository.findById(bedId)
                .orElseThrow(() -> new RuntimeException("Giường bệnh không tồn tại với ID: " + bedId));
        
        bed.setIsOccupied(true);
        bed.setEmployeeCode(employeeCode);
        bed.setEmployeeName(employeeName);
        bed.setSickness(sickness);
        bed.setAdmitTime(new Date());
        if (factory != null && !factory.trim().isEmpty()) {
            bed.setFactory(factory);
        }
        return bedRepository.save(bed);
    }

    @Transactional
    public ClinicBed dischargePatient(Integer bedId) {
        ClinicBed bed = bedRepository.findById(bedId)
                .orElseThrow(() -> new RuntimeException("Giường bệnh không tồn tại với ID: " + bedId));

        if (Boolean.TRUE.equals(bed.getIsOccupied())) {
            ClinicBedHistory history = new ClinicBedHistory();
            history.setBedName(bed.getBedName());
            history.setEmployeeCode(bed.getEmployeeCode());
            history.setEmployeeName(bed.getEmployeeName());
            history.setSickness(bed.getSickness());
            history.setAdmitTime(bed.getAdmitTime());
            history.setDischargeTime(new Date());
            history.setFactory(bed.getFactory());
            historyRepository.save(history);
        }

        bed.setIsOccupied(false);
        bed.setEmployeeCode(null);
        bed.setEmployeeName(null);
        bed.setSickness(null);
        bed.setAdmitTime(null);
        // We keep the factory property of the bed as it indicates where the bed is physically located.
        return bedRepository.save(bed);
    }

    public List<ClinicBedHistory> getHistory(String factory, Date fromDate, Date toDate) {
        return historyRepository.filterHistory(factory, fromDate, toDate);
    }
}
