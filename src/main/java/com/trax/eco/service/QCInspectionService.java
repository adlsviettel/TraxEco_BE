package com.trax.eco.service;

import com.trax.eco.dto.MeasurementUpdateRequest;
import com.trax.eco.dto.RollDataDTO;
import com.trax.eco.repository.QCInspectionRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;

@Service
public class QCInspectionService {

    @Autowired
    private QCInspectionRepository qcRepository;

    @Autowired
    private SimpMessagingTemplate messagingTemplate;

    public RollDataDTO getRollInformation(String qrCode) {
        RollDataDTO roll = qcRepository.getRollData(qrCode);
        if (roll != null) {
            roll.setDefects(qcRepository.getDefects(qrCode));
        }
        return roll;
    }

    public void updateMeasurements(String qrCode, MeasurementUpdateRequest request) {
        qcRepository.updateMeasurements(qrCode, request);
        // Broadcast event to WebSocket topic for the Dashboard
        messagingTemplate.convertAndSend("/topic/qc-updates", 
            "{\"qrCode\": \"" + qrCode + "\", \"event\": \"MEASUREMENTS_UPDATED\"}");
    }

    public java.util.List<com.trax.eco.dto.DefectDTO> getMasterDefects() {
        return qcRepository.getMasterDefects();
    }

    public com.trax.eco.dto.DefectDTO addDefect(String qrCode, com.trax.eco.dto.DefectDTO defect) {
        com.trax.eco.dto.DefectDTO savedDefect = qcRepository.addDefect(qrCode, defect);
        messagingTemplate.convertAndSend("/topic/qc-scans", qrCode);
        return savedDefect;
    }

    public void deleteDefect(String qrCode, Integer id) {
        qcRepository.deleteDefect(id);
        messagingTemplate.convertAndSend("/topic/qc-scans", qrCode);
    }
}
