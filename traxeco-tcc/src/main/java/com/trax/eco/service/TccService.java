package com.trax.eco.service;

import com.trax.eco.dto.request.TccCreateRequest;
import com.trax.eco.dto.request.TccUpdateProgressRequest;
import com.trax.eco.dto.response.TccAnalyticsResponse;
import com.trax.eco.entity.TccMetadata;
import com.trax.eco.entity.TccRequest;
import com.trax.eco.entity.TccMachineTemplate;
import com.trax.eco.entity.TccFactoryCapacity;
import com.trax.eco.dto.response.TccLeadTimeConfigResponse;
import com.trax.eco.exception.ResourceNotFoundException;
import com.trax.eco.repository.TccMetadataRepository;
import com.trax.eco.repository.TccRequestRepository;
import com.trax.eco.repository.TccMachineTemplateRepository;
import com.trax.eco.repository.TccAppConfigRepository;
import com.trax.eco.repository.TccFactoryCapacityRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class TccService {

    private final TccRequestRepository requestRepository;
    private final TccMetadataRepository metadataRepository;
    private final TccMachineTemplateRepository machineTemplateRepository;
    private final TccAppConfigRepository configRepository;
    private final EmailService emailService;
    private final TelegramService telegramService;
    private final PermissionService permissionService;
    private final TccFactoryCapacityRepository factoryCapacityRepository;
    private final DataSource dataSource;

    public Map<String, List<String>> getMetadata() {
        List<TccMetadata> metaList = metadataRepository.findByIsActiveTrueOrderByCategoryAscSortOrderAsc();
        Map<String, List<String>> result = new HashMap<>();
        for (TccMetadata m : metaList) {
            result.computeIfAbsent(m.getCategory(), k -> new ArrayList<>()).add(m.getValue());
        }
        return result;
    }

    @Transactional
    public TccMetadata addMetadata(String category, String value) {
        return metadataRepository.findFirstByCategoryAndValueIgnoreCase(category, value)
            .map(m -> {
                m.setIsActive(true);
                return metadataRepository.save(m);
            })
            .orElseGet(() -> {
                TccMetadata m = new TccMetadata();
                m.setCategory(category);
                m.setValue(value);
                m.setIsActive(true);
                m.setSortOrder(0);
                return metadataRepository.save(m);
            });
    }

    @Transactional
    public void deleteMetadata(String category, String value) {
        metadataRepository.findFirstByCategoryAndValueIgnoreCase(category, value).ifPresent(m -> {
            m.setIsActive(false);
            metadataRepository.save(m);
        });
    }

    @Transactional
    public TccMetadata updateMetadata(String category, String oldValue, String newValue) {
        return metadataRepository.findFirstByCategoryAndValueIgnoreCase(category, oldValue)
            .map(m -> {
                m.setValue(newValue);
                return metadataRepository.save(m);
            })
            .orElseThrow(() -> new ResourceNotFoundException("Metadata not found: " + oldValue));
    }

    public List<TccMachineTemplate> getMachineTemplates() {
        List<TccMachineTemplate> list = new ArrayList<>();
        String sql = "SELECT Id, Factory, MachineType, MachineDimension, IsActive FROM TCC_MachineTemplates WHERE IsActive = 1";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(TccMachineTemplate.builder()
                        .id(rs.getLong("Id"))
                        .factory(rs.getString("Factory"))
                        .machineType(rs.getString("MachineType"))
                        .machineDimension(rs.getString("MachineDimension"))
                        .isActive(rs.getBoolean("IsActive"))
                        .build());
            }
        } catch (SQLException e) {
            throw new RuntimeException("DB Error loading machine templates: " + e.getMessage(), e);
        }
        return list;
    }

    public List<com.trax.eco.dto.response.TccLeadTimeConfigResponse> getLeadTimeConfigs() {
        List<com.trax.eco.dto.response.TccLeadTimeConfigResponse> list = new ArrayList<>();
        String sql = "SELECT Id, FactoryName, ProcessType, LeadTimeDays FROM TCC_LeadTimeConfig";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Integer leadTimeDays = rs.getObject("LeadTimeDays") != null ? rs.getInt("LeadTimeDays") : null;
                list.add(com.trax.eco.dto.response.TccLeadTimeConfigResponse.builder()
                        .id(rs.getLong("Id"))
                        .factoryName(rs.getString("FactoryName"))
                        .processType(rs.getString("ProcessType"))
                        .leadTimeDays(leadTimeDays)
                        .build());
            }
        } catch (SQLException e) {
            throw new RuntimeException("DB Error loading lead time configs: " + e.getMessage(), e);
        }
        return list;
    }

    public com.trax.eco.dto.response.TccLeadTimeConfigResponse addLeadTimeConfig(com.trax.eco.dto.response.TccLeadTimeConfigResponse dto) {
        String sql = "INSERT INTO TCC_LeadTimeConfig (FactoryName, ProcessType, LeadTimeDays) VALUES (?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, dto.getFactoryName());
            ps.setString(2, dto.getProcessType());
            if (dto.getLeadTimeDays() != null) {
                ps.setInt(3, dto.getLeadTimeDays());
            } else {
                ps.setNull(3, java.sql.Types.INTEGER);
            }
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    dto.setId(rs.getLong(1));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Error adding lead time config: " + e.getMessage(), e);
        }
        return dto;
    }

    public void deleteLeadTimeConfig(Long id) {
        String sql = "DELETE FROM TCC_LeadTimeConfig WHERE Id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, id);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Error deleting lead time config: " + e.getMessage(), e);
        }
    }

    public com.trax.eco.dto.response.TccLeadTimeConfigResponse updateLeadTimeConfig(Long id, com.trax.eco.dto.response.TccLeadTimeConfigResponse dto) {
        String sql = "UPDATE TCC_LeadTimeConfig SET FactoryName = ?, ProcessType = ?, LeadTimeDays = ? WHERE Id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, dto.getFactoryName());
            ps.setString(2, dto.getProcessType());
            if (dto.getLeadTimeDays() != null) {
                ps.setInt(3, dto.getLeadTimeDays());
            } else {
                ps.setNull(3, java.sql.Types.INTEGER);
            }
            ps.setLong(4, id);
            
            int rows = ps.executeUpdate();
            if (rows == 0) {
                throw new ResourceNotFoundException("Lead Time Config not found: " + id);
            }
            dto.setId(id);
        } catch (SQLException e) {
            throw new RuntimeException("Error updating lead time config: " + e.getMessage(), e);
        }
        return dto;
    }

    @Transactional
    public TccMachineTemplate createMachineTemplate(TccMachineTemplate template) {
        template.setIsActive(true);
        return machineTemplateRepository.save(template);
    }

    @Transactional
    public TccMachineTemplate updateMachineTemplate(Long id, TccMachineTemplate update) {
        TccMachineTemplate existing = machineTemplateRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Machine Template not found"));
        existing.setFactory(update.getFactory());
        existing.setMachineType(update.getMachineType());
        existing.setMachineDimension(update.getMachineDimension());
        if (update.getIsActive() != null) {
            existing.setIsActive(update.getIsActive());
        }
        return machineTemplateRepository.save(existing);
    }

    @Transactional
    public void deleteMachineTemplate(Long id) {
        TccMachineTemplate existing = machineTemplateRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Machine Template not found"));
        existing.setIsActive(false);
        machineTemplateRepository.save(existing);
    }

    public List<TccRequest> getRequests(String customer, String factory, String season, String status, LocalDate fromDate, LocalDate toDate) {
        LocalDateTime fromLDT = fromDate != null ? fromDate.atStartOfDay() : null;
        LocalDateTime toLDT = toDate != null ? toDate.atTime(23, 59, 59, 999999000) : null;
        List<TccRequest> list = requestRepository.findFiltered(customer, factory, season, status, fromLDT, toLDT);
        resolveRequesterNames(list);
        return list;
    }

    private TccMetadata saveMetadataIfNew(String category, String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        String trimmedVal = value.trim();
        Optional<TccMetadata> existing = metadataRepository.findFirstByCategoryAndValueIgnoreCase(category, trimmedVal);
        if (existing.isPresent()) {
            TccMetadata meta = existing.get();
            if (!meta.getIsActive()) {
                meta.setIsActive(true);
                return metadataRepository.save(meta);
            }
            return meta;
        } else {
            List<TccMetadata> current = metadataRepository.findByCategoryAndIsActiveTrueOrderBySortOrderAsc(category);
            int nextSortOrder = current.isEmpty() ? 1 : current.get(current.size() - 1).getSortOrder() + 1;
            
            TccMetadata newMeta = TccMetadata.builder()
                    .category(category)
                    .value(trimmedVal)
                    .sortOrder(nextSortOrder)
                    .isActive(true)
                    .build();
            return metadataRepository.save(newMeta);
        }
    }

    @Transactional
    public TccRequest createRequest(TccCreateRequest dto, String currentUser) {
        String monthYear = LocalDate.now().format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
        String requestId = generateRequestId(monthYear);

        TccMetadata customerEntity = saveMetadataIfNew("customer", dto.getCustomer());
        TccMetadata factoryEntity = saveMetadataIfNew("factory", dto.getFactory());
        TccMetadata sampleStageEntity = saveMetadataIfNew("sampleStage", dto.getSampleStage());
        saveMetadataIfNew("season", dto.getSeason());
        saveMetadataIfNew("productType", dto.getProductType());
        
        TccMachineTemplate machineTemplateEntity = null;
        if (dto.getFactory() != null && dto.getMachineType() != null) {
            String dimension = dto.getMachineDimension() != null ? dto.getMachineDimension() : "";
            machineTemplateEntity = machineTemplateRepository.findFirstByFactoryAndMachineTypeAndMachineDimension(
                dto.getFactory(), dto.getMachineType(), dimension
            ).orElse(null);
        }

        Boolean isPriority = dto.getIsPriority() != null ? dto.getIsPriority() : false;
        String queueStatus = dto.getQueueStatus();
        if (queueStatus == null && (isPriority || (dto.getPriorityReason() != null && !dto.getPriorityReason().trim().isEmpty()))) {
            queueStatus = "Pending";
        }

        if (dto.getFactory() != null && dto.getExpectedDeliveryDate() != null) {
            java.util.Optional<TccFactoryCapacity> capacityOpt = factoryCapacityRepository.findByFactoryNameIgnoreCaseAndIsActiveTrue(dto.getFactory());
            if (capacityOpt.isPresent()) {
                long currentCount = requestRepository.countActiveRequestsByFactoryAndDeliveryDate(dto.getFactory(), dto.getExpectedDeliveryDate());
                if (currentCount >= capacityOpt.get().getMaxDailyRequests()) {
                    // Capacity full → queue this request for approval
                    queueStatus = "Pending";
                }
            }
        }

        TccRequest request = TccRequest.builder()
                .requestId(requestId)
                .monthYear(monthYear)
                .requesterName(dto.getRequesterName() != null ? dto.getRequesterName() : currentUser)
                .customerEntity(customerEntity)
                .season(dto.getSeason())
                .styleNumber(dto.getStyleNumber())
                .productType(dto.getProductType())
                .sampleStageEntity(sampleStageEntity)
                .factoryEntity(factoryEntity)
                .fabricDeliveryDate(dto.getFabricDeliveryDate())
                .fabricNoNeed(dto.getFabricNoNeed())
                .paperPatternDeliveryDate(dto.getPaperPatternDeliveryDate())
                .paperPatternNoNeed(dto.getPaperPatternNoNeed())
                .trimDeliveryDate(dto.getTrimDeliveryDate())
                .trimNoNeed(dto.getTrimNoNeed())
                .sampleSketchDeliveryDate(dto.getSampleSketchDeliveryDate())
                .sampleSketchNoNeed(dto.getSampleSketchNoNeed())
                .processType(dto.getProcessType())
                .operationDescription(dto.getOperationDescription())
                .machineTemplateEntity(machineTemplateEntity)
                .sizesRequired(dto.getSizesRequired())
                .isPriority(isPriority)
                .priorityReason(dto.getPriorityReason())
                .expectedDeliveryDate(dto.getExpectedDeliveryDate())
                .lineQuantity(dto.getLineQuantity())
                .templateQty(dto.getTemplateQty())
                .status("Not Started")
                .queueStatus(queueStatus)
                .updatedBy(currentUser)
                .build();

        TccRequest saved = requestRepository.save(request);
        resolveRequesterName(saved);
        sendTelegramNotificationAsync("New Request Created", saved);
        return saved;
    }

    public TccRequest getRequestById(String requestId) {
        return requestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("TCC Request not found with ID: " + requestId));
    }

    @Transactional
    public TccRequest updateFabricDeliveryDate(String requestId, LocalDate date, String currentUser) {
        TccRequest request = requestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("TCC Request not found with ID: " + requestId));
        
        request.setFabricDeliveryDate(date);
        request.setUpdatedBy(currentUser);
        TccRequest saved = requestRepository.save(request);
        resolveRequesterName(saved);
        return saved;
    }

    @Transactional
    public TccRequest updateProgress(String requestId, TccUpdateProgressRequest dto, String currentUser) {
        TccRequest request = requestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("TCC Request not found with ID: " + requestId));

        String oldStatus = request.getStatus();

        // Update Request Details fields if modified
        if (dto.getRequesterName() != null) request.setRequesterName(dto.getRequesterName());
        if (dto.getCustomer() != null) {
            TccMetadata customerEntity = saveMetadataIfNew("customer", dto.getCustomer());
            request.setCustomerEntity(customerEntity);
        }
        if (dto.getSeason() != null) {
            saveMetadataIfNew("season", dto.getSeason());
            request.setSeason(dto.getSeason());
        }
        if (dto.getStyleNumber() != null) request.setStyleNumber(dto.getStyleNumber());
        if (dto.getProductType() != null) {
            saveMetadataIfNew("productType", dto.getProductType());
            request.setProductType(dto.getProductType());
        }
        if (dto.getSampleStage() != null) {
            TccMetadata sampleStageEntity = saveMetadataIfNew("sampleStage", dto.getSampleStage());
            request.setSampleStageEntity(sampleStageEntity);
        }
        if (dto.getFactory() != null) {
            TccMetadata factoryEntity = saveMetadataIfNew("factory", dto.getFactory());
            request.setFactoryEntity(factoryEntity);
        }
        
        if (Boolean.TRUE.equals(dto.getClearFabricDeliveryDate())) request.setFabricDeliveryDate(null);
        else if (dto.getFabricDeliveryDate() != null) request.setFabricDeliveryDate(dto.getFabricDeliveryDate());
        if (dto.getFabricNoNeed() != null) request.setFabricNoNeed(dto.getFabricNoNeed());

        if (Boolean.TRUE.equals(dto.getClearPaperPatternDeliveryDate())) request.setPaperPatternDeliveryDate(null);
        else if (dto.getPaperPatternDeliveryDate() != null) request.setPaperPatternDeliveryDate(dto.getPaperPatternDeliveryDate());
        if (dto.getPaperPatternNoNeed() != null) request.setPaperPatternNoNeed(dto.getPaperPatternNoNeed());

        if (Boolean.TRUE.equals(dto.getClearTrimDeliveryDate())) request.setTrimDeliveryDate(null);
        else if (dto.getTrimDeliveryDate() != null) request.setTrimDeliveryDate(dto.getTrimDeliveryDate());
        if (dto.getTrimNoNeed() != null) request.setTrimNoNeed(dto.getTrimNoNeed());

        if (Boolean.TRUE.equals(dto.getClearSampleSketchDeliveryDate())) request.setSampleSketchDeliveryDate(null);
        else if (dto.getSampleSketchDeliveryDate() != null) request.setSampleSketchDeliveryDate(dto.getSampleSketchDeliveryDate());
        if (dto.getSampleSketchNoNeed() != null) request.setSampleSketchNoNeed(dto.getSampleSketchNoNeed());
        if (dto.getProcessType() != null) request.setProcessType(dto.getProcessType());
        if (dto.getOperationDescription() != null) request.setOperationDescription(dto.getOperationDescription());
        
        // Resolve machine template if factory/machine info is changed
        if (dto.getMachineType() != null || dto.getMachineDimension() != null) {
            String factory = dto.getFactory() != null ? dto.getFactory() : (request.getFactoryEntity() != null ? request.getFactoryEntity().getValue() : null);
            String machineType = dto.getMachineType() != null ? dto.getMachineType() : request.getMachineType();
            String machineDimension = dto.getMachineDimension() != null ? dto.getMachineDimension() : request.getMachineDimension();
            
            if (factory != null && machineType != null) {
                String dim = machineDimension != null ? machineDimension : "";
                TccMachineTemplate machineTemplateEntity = machineTemplateRepository.findFirstByFactoryAndMachineTypeAndMachineDimension(
                    factory, machineType, dim
                ).orElse(null);
                request.setMachineTemplateEntity(machineTemplateEntity);
            }
        }
        
        if (dto.getSizesRequired() != null) request.setSizesRequired(dto.getSizesRequired());
        if (dto.getIsPriority() != null) request.setIsPriority(dto.getIsPriority());
        if (dto.getPriorityReason() != null) request.setPriorityReason(dto.getPriorityReason());

        if (Boolean.TRUE.equals(dto.getClearFabricReceivedDate()) || Boolean.TRUE.equals(dto.getClearMaterialReceivedDate())) {
            request.setFabricReceivedDate(null);
        } else if (dto.getFabricReceivedDate() != null) {
            request.setFabricReceivedDate(dto.getFabricReceivedDate());
        } else if (dto.getMaterialReceivedDate() != null) {
            request.setFabricReceivedDate(dto.getMaterialReceivedDate());
        }

        if (Boolean.TRUE.equals(dto.getClearPaperPatternReceivedDate())) request.setPaperPatternReceivedDate(null);
        else if (dto.getPaperPatternReceivedDate() != null) request.setPaperPatternReceivedDate(dto.getPaperPatternReceivedDate());

        if (Boolean.TRUE.equals(dto.getClearTrimReceivedDate())) request.setTrimReceivedDate(null);
        else if (dto.getTrimReceivedDate() != null) request.setTrimReceivedDate(dto.getTrimReceivedDate());

        if (Boolean.TRUE.equals(dto.getClearSampleSketchReceivedDate())) request.setSampleSketchReceivedDate(null);
        else if (dto.getSampleSketchReceivedDate() != null) request.setSampleSketchReceivedDate(dto.getSampleSketchReceivedDate());

        if (Boolean.TRUE.equals(dto.getClearStartDate())) request.setStartDate(null);
        else if (dto.getStartDate() != null) request.setStartDate(dto.getStartDate());

        if (Boolean.TRUE.equals(dto.getClearFinishedDate())) request.setFinishedDate(null);
        else if (dto.getFinishedDate() != null) request.setFinishedDate(dto.getFinishedDate());

        if (Boolean.TRUE.equals(dto.getClearExpectedDeliveryDate())) request.setExpectedDeliveryDate(null);
        else if (dto.getExpectedDeliveryDate() != null) request.setExpectedDeliveryDate(dto.getExpectedDeliveryDate());
        if (dto.getStatus() != null) request.setStatus(dto.getStatus());
        if (dto.getDeveloperName() != null) {
            request.setDeveloperName(dto.getDeveloperName());
            saveMetadataIfNew("developer", dto.getDeveloperName());
        }
        if (dto.getDelayRemakeReason() != null) request.setDelayRemakeReason(dto.getDelayRemakeReason());
        if (dto.getTemplateQty() != null) request.setTemplateQty(dto.getTemplateQty());
        if (dto.getTemplateType() != null) request.setTemplateType(dto.getTemplateType());
        if (dto.getRemarks() != null) request.setRemarks(dto.getRemarks());
        if (dto.getComments() != null) request.setComments(dto.getComments());
        
        if (Boolean.TRUE.equals(dto.getClearReleasedDate())) request.setReleasedDate(null);
        else if (dto.getReleasedDate() != null) request.setReleasedDate(dto.getReleasedDate());

        if (Boolean.TRUE.equals(dto.getClearConfirmDeliveryDate())) request.setConfirmDeliveryDate(null);
        else if (dto.getConfirmDeliveryDate() != null) request.setConfirmDeliveryDate(dto.getConfirmDeliveryDate());

        if (dto.getConfirmStatus() != null) request.setConfirmStatus(dto.getConfirmStatus());

        request.setUpdatedBy(currentUser);
        TccRequest saved = requestRepository.save(request);
        resolveRequesterName(saved);
        
        if ("Completed".equalsIgnoreCase(dto.getStatus()) && !"Completed".equalsIgnoreCase(oldStatus)) {
            sendCompletedEmailAsync(saved);
            sendTelegramNotificationAsync("Request Completed", saved);
        } else if (dto.getStatus() != null && !dto.getStatus().equalsIgnoreCase(oldStatus)) {
            sendTelegramNotificationAsync("Status Changed to " + dto.getStatus(), saved);
        } else {
            sendTelegramNotificationAsync("Request Progress Updated", saved);
        }
        
        return saved;
    }

    private void sendTelegramNotificationAsync(String eventTitle, TccRequest req) {
        if (telegramService == null || req == null) return;
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            try {
                StringBuilder sb = new StringBuilder();
                sb.append("<b>📢 [TCC System] ").append(eventTitle).append("</b>\n\n");
                sb.append("🆔 <b>Request ID:</b> ").append(req.getRequestId() != null ? req.getRequestId() : "-").append("\n");
                sb.append("👤 <b>Requester:</b> ").append(req.getRequesterName() != null ? req.getRequesterName() : "-").append("\n");
                sb.append("🏢 <b>Customer:</b> ").append(req.getCustomer() != null ? req.getCustomer() : "-").append("\n");
                sb.append("🏭 <b>Factory:</b> ").append(req.getFactory() != null ? req.getFactory() : "-").append("\n");
                sb.append("👗 <b>Style:</b> ").append(req.getStyleNumber() != null ? req.getStyleNumber() : "-").append("\n");
                sb.append("📊 <b>Status:</b> ").append(req.getStatus() != null ? req.getStatus() : "-").append("\n");
                if (req.getConfirmStatus() != null) {
                    sb.append("✔️ <b>Confirm Status:</b> ").append(req.getConfirmStatus()).append("\n");
                }
                if (req.getProcessType() != null) {
                    sb.append("⚙️ <b>Process Type:</b> ").append(req.getProcessType()).append("\n");
                }
                if (req.getDeveloperName() != null && !req.getDeveloperName().trim().isEmpty()) {
                    sb.append("👨‍💻 <b>Designer:</b> ").append(req.getDeveloperName()).append("\n");
                }
                if (req.getPaperPatternReceivedDate() != null) {
                    sb.append("📄 <b>Paper Pattern Rec.:</b> ").append(req.getPaperPatternReceivedDate()).append("\n");
                }
                if (req.getTrimReceivedDate() != null) {
                    sb.append("✂️ <b>Trim Rec.:</b> ").append(req.getTrimReceivedDate()).append("\n");
                }
                if (req.getFabricReceivedDate() != null) {
                    sb.append("🧵 <b>Fabric Rec.:</b> ").append(req.getFabricReceivedDate()).append("\n");
                }
                if (req.getSampleSketchReceivedDate() != null) {
                    sb.append("🎨 <b>Sample/Sketch Rec.:</b> ").append(req.getSampleSketchReceivedDate()).append("\n");
                }
                if (req.getExpectedDeliveryDate() != null) {
                    sb.append("📅 <b>Expected Delivery:</b> ").append(req.getExpectedDeliveryDate()).append("\n");
                }
                if (req.getRemarks() != null && !req.getRemarks().trim().isEmpty()) {
                    sb.append("💬 <b>Remarks:</b> ").append(req.getRemarks()).append("\n");
                }
                if (req.getUpdatedBy() != null) {
                    sb.append("✍️ <b>Updated By:</b> ").append(req.getUpdatedBy()).append("\n");
                }
                telegramService.sendNotification(sb.toString(), "HTML");
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger(TccService.class).error("Failed to send Telegram notification for {}", req.getRequestId(), e);
            }
        });
    }

    private void sendCompletedEmailAsync(TccRequest req) {
        ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
        java.util.concurrent.CompletableFuture.runAsync(() -> {
            Thread.currentThread().setContextClassLoader(contextClassLoader);
            try {
                String template = configRepository.findById("EMAIL_TEMPLATE_COMPLETED")
                        .map(com.trax.eco.entity.TccAppConfig::getConfigValue)
                        .orElse("<p>Thông báo đến bạn Request <strong><RequestID></strong> đã được hoàn thành.</p>");

                String content = template
                        .replace("<RequestID>", req.getRequestId() != null ? req.getRequestId() : "")
                        .replace("&lt;RequestID&gt;", req.getRequestId() != null ? req.getRequestId() : "")
                        .replace("<Customer>", req.getCustomer() != null ? req.getCustomer() : "")
                        .replace("&lt;Customer&gt;", req.getCustomer() != null ? req.getCustomer() : "")
                        .replace("<Factory>", req.getFactory() != null ? req.getFactory() : "")
                        .replace("&lt;Factory&gt;", req.getFactory() != null ? req.getFactory() : "")
                        .replace("<SampleStage>", req.getSampleStage() != null ? req.getSampleStage() : "")
                        .replace("&lt;SampleStage&gt;", req.getSampleStage() != null ? req.getSampleStage() : "")
                        .replace("<MachineType>", req.getMachineType() != null ? req.getMachineType() : "")
                        .replace("&lt;MachineType&gt;", req.getMachineType() != null ? req.getMachineType() : "")
                        .replace("<Season>", req.getSeason() != null ? req.getSeason() : "")
                        .replace("&lt;Season&gt;", req.getSeason() != null ? req.getSeason() : "")
                        .replace("<Style>", req.getStyleNumber() != null ? req.getStyleNumber() : "")
                        .replace("&lt;Style&gt;", req.getStyleNumber() != null ? req.getStyleNumber() : "")
                        .replace("<Item>", req.getProductType() != null ? req.getProductType() : "")
                        .replace("&lt;Item&gt;", req.getProductType() != null ? req.getProductType() : "")
                        .replace("<Process>", req.getProcessType() != null ? req.getProcessType() : "")
                        .replace("&lt;Process&gt;", req.getProcessType() != null ? req.getProcessType() : "")
                        .replace("<Operation>", req.getOperationDescription() != null ? req.getOperationDescription() : "")
                        .replace("&lt;Operation&gt;", req.getOperationDescription() != null ? req.getOperationDescription() : "")
                        .replace("<TemplateDesigner>", req.getDeveloperName() != null ? req.getDeveloperName() : "")
                        .replace("&lt;TemplateDesigner&gt;", req.getDeveloperName() != null ? req.getDeveloperName() : "")
                        .replace("<Status>", req.getStatus() != null ? req.getStatus() : "")
                        .replace("&lt;Status&gt;", req.getStatus() != null ? req.getStatus() : "")
                        .replace("<ExpectedDeliveryDate>", req.getExpectedDeliveryDate() != null ? req.getExpectedDeliveryDate().toString() : "")
                        .replace("&lt;ExpectedDeliveryDate&gt;", req.getExpectedDeliveryDate() != null ? req.getExpectedDeliveryDate().toString() : "")
                        .replace("<RequesterName>", req.getRequesterName() != null ? req.getRequesterName() : "")
                        .replace("&lt;RequesterName&gt;", req.getRequesterName() != null ? req.getRequesterName() : "")
                        .replace("<UpdatedBy>", req.getUpdatedBy() != null ? req.getUpdatedBy() : "")
                        .replace("&lt;UpdatedBy&gt;", req.getUpdatedBy() != null ? req.getUpdatedBy() : "");

                List<String> emails = permissionService.getTccUsersEmails();
                String requesterEmail = permissionService.getUserEmail(req.getRequesterName());
                
                if (requesterEmail != null && !requesterEmail.trim().isEmpty()) {
                    boolean alreadyInList = false;
                    for (String em : emails) {
                        if (em.trim().equalsIgnoreCase(requesterEmail.trim())) {
                            alreadyInList = true;
                            break;
                        }
                    }
                    if (!alreadyInList) {
                        emails.add(0, requesterEmail.trim());
                    }
                }
                
                if (!emails.isEmpty()) {
                    emailService.sendHtmlEmail(
                            emails.toArray(new String[0]),
                            "TCC Notification: Request " + req.getRequestId() + " Completed",
                            content
                    );
                }
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger(TccService.class).error("Failed to send completed email for {}", req.getRequestId(), e);
            }
        });
    }

    public TccAnalyticsResponse getAnalytics() {
        List<TccRequest> all = requestRepository.findAll();
        
        int totalInput = all.size();
        List<TccRequest> completed = all.stream().filter(r -> "Completed".equalsIgnoreCase(r.getStatus())).collect(Collectors.toList());
        int totalOutput = completed.size();
        int inProcess = (int) all.stream().filter(r -> "Work in Progress".equalsIgnoreCase(r.getStatus())).count();
        int notStarted = (int) all.stream().filter(r -> "Not Started".equalsIgnoreCase(r.getStatus())).count();
        int remake = (int) all.stream().filter(r -> "Remake".equalsIgnoreCase(r.getStatus())).count();

        double completionRate = totalInput == 0 ? 0 : (double) totalOutput / totalInput;

        long totalDays = 0;
        int countWithDates = 0;
        int totalDelivery = 0;

        for (TccRequest r : completed) {
            if (r.getStartDate() != null && r.getFinishedDate() != null) {
                long diff = ChronoUnit.DAYS.between(r.getStartDate(), r.getFinishedDate());
                totalDays += Math.max(0, diff);
                countWithDates++;
            }
            if (r.getTemplateQty() != null) {
                totalDelivery += r.getTemplateQty();
            }
        }
        double avgWorkingDays = countWithDates == 0 ? 0 : (double) totalDays / countWithDates;

        // Group by month
        Map<String, Long> byMonthMap = all.stream()
                .filter(r -> r.getMonthYear() != null)
                .collect(Collectors.groupingBy(TccRequest::getMonthYear, Collectors.counting()));
        
        List<TccAnalyticsResponse.ChartData> byMonth = byMonthMap.entrySet().stream()
                .map(e -> TccAnalyticsResponse.ChartData.builder().month(e.getKey()).count(e.getValue().intValue()).build())
                .collect(Collectors.toList());

        // Group by customer
        Map<String, Long> byCustomerMap = all.stream()
                .filter(r -> r.getCustomer() != null)
                .collect(Collectors.groupingBy(TccRequest::getCustomer, Collectors.counting()));

        List<TccAnalyticsResponse.CustomerChartData> byCustomer = byCustomerMap.entrySet().stream()
                .map(e -> TccAnalyticsResponse.CustomerChartData.builder().customer(e.getKey()).count(e.getValue().intValue()).build())
                .sorted((a, b) -> Integer.compare(b.getCount(), a.getCount())) // Descending
                .collect(Collectors.toList());

        // By Status
        List<TccAnalyticsResponse.StatusChartData> byStatus = Arrays.asList(
                TccAnalyticsResponse.StatusChartData.builder().status("Completed").count(totalOutput).build(),
                TccAnalyticsResponse.StatusChartData.builder().status("Work in Progress").count(inProcess).build(),
                TccAnalyticsResponse.StatusChartData.builder().status("Not Started").count(notStarted).build(),
                TccAnalyticsResponse.StatusChartData.builder().status("Remake").count(remake).build()
        );

        return TccAnalyticsResponse.builder()
                .totalInput(totalInput)
                .totalOutput(totalOutput)
                .inProcess(inProcess)
                .notStarted(notStarted)
                .completionRate(completionRate)
                .avgWorkingDays(avgWorkingDays)
                .totalDelivery(totalDelivery)
                .byMonth(byMonth)
                .byCustomer(byCustomer)
                .byStatus(byStatus)
                .build();
    }

    @Transactional
    public void deleteRequest(String requestId) {
        TccRequest request = requestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResourceNotFoundException("TCC Request not found with ID: " + requestId));
        requestRepository.delete(request);
    }

    @Transactional
    public void importRequests(List<com.trax.eco.dto.request.TccImportRequest> importList, String currentUser) {
        for (com.trax.eco.dto.request.TccImportRequest dto : importList) {
            if (dto.getRequestId() == null || dto.getRequestId().trim().isEmpty()) {
                continue;
            }
            String trimmedId = dto.getRequestId().trim();
            
            // Check if existing
            TccRequest request = requestRepository.findByRequestId(trimmedId)
                    .orElse(new TccRequest());
            
            request.setRequestId(trimmedId);
            request.setCreatedAt(dto.getCreatedAt() != null ? dto.getCreatedAt() : LocalDateTime.now());
            request.setMonthYear(dto.getMonthYear());
            request.setRequesterName(dto.getRequesterName() != null ? dto.getRequesterName() : "SYSTEM");
            
            TccMetadata customerEntity = saveMetadataIfNew("customer", dto.getCustomer() != null ? dto.getCustomer() : "Unknown");
            request.setCustomerEntity(customerEntity);
            
            request.setSeason(dto.getSeason());
            request.setStyleNumber(dto.getStyleNumber());
            request.setProductType(dto.getProductType());
            
            TccMetadata sampleStageEntity = saveMetadataIfNew("sampleStage", dto.getSampleStage());
            request.setSampleStageEntity(sampleStageEntity);
            
            TccMetadata factoryEntity = saveMetadataIfNew("factory", dto.getFactory() != null ? dto.getFactory() : "TCC");
            request.setFactoryEntity(factoryEntity);
            
            request.setFabricDeliveryDate(dto.getFabricDeliveryDate());
            request.setFabricNoNeed(dto.getFabricNoNeed());
            request.setPaperPatternDeliveryDate(dto.getPaperPatternDeliveryDate());
            request.setPaperPatternNoNeed(dto.getPaperPatternNoNeed());
            request.setTrimDeliveryDate(dto.getTrimDeliveryDate());
            request.setTrimNoNeed(dto.getTrimNoNeed());
            request.setSampleSketchDeliveryDate(dto.getSampleSketchDeliveryDate());
            request.setSampleSketchNoNeed(dto.getSampleSketchNoNeed());
            request.setProcessType(dto.getProcessType() != null ? dto.getProcessType() : "Light Process");
            request.setOperationDescription(dto.getOperationDescription());
            
            TccMachineTemplate machineTemplateEntity = null;
            if (dto.getFactory() != null && dto.getMachineType() != null) {
                String dimension = dto.getMachineDimension() != null ? dto.getMachineDimension() : "";
                machineTemplateEntity = machineTemplateRepository.findFirstByFactoryAndMachineTypeAndMachineDimension(
                    dto.getFactory(), dto.getMachineType(), dimension
                ).orElse(null);
            }
            request.setMachineTemplateEntity(machineTemplateEntity);
            request.setSizesRequired(dto.getSizesRequired());
            request.setIsPriority(dto.getIsPriority() != null ? dto.getIsPriority() : false);
            request.setPriorityReason(dto.getPriorityReason());
            request.setExpectedDeliveryDate(dto.getExpectedDeliveryDate());
            request.setLineQuantity(dto.getLineQuantity());
            
            request.setMaterialReceivedDate(dto.getMaterialReceivedDate());
            request.setStartDate(dto.getStartDate());
            request.setFinishedDate(dto.getFinishedDate());
            request.setStatus(dto.getStatus() != null ? dto.getStatus() : "Not Started");
            request.setDelayRemakeReason(dto.getDelayRemakeReason());
            request.setTemplateQty(dto.getTemplateQty());
            request.setReleasedDate(dto.getReleasedDate());
            request.setDeveloperName(dto.getDeveloperName());
            request.setComments(dto.getComments());
            request.setRemarks(dto.getRemarks());
            
            request.setUpdatedBy(currentUser);
            
            requestRepository.save(request);
            
            // Save metadata as active if new
            saveMetadataIfNew("customer", dto.getCustomer());
            saveMetadataIfNew("factory", dto.getFactory());
            saveMetadataIfNew("sampleStage", dto.getSampleStage());
            saveMetadataIfNew("developer", dto.getDeveloperName());
            saveMetadataIfNew("season", dto.getSeason());
            saveMetadataIfNew("productType", dto.getProductType());
        }
    }

    private synchronized String generateRequestId(String monthYear) {
        Optional<String> lastReqOpt = requestRepository.findLastRequestIdByMonthYear(monthYear);
        int nextNum = 1;
        if (lastReqOpt.isPresent()) {
            String lastReq = lastReqOpt.get();
            // Format: TCC-MMYY-001
            try {
                String[] parts = lastReq.split("-");
                if (parts.length == 3) {
                    nextNum = Integer.parseInt(parts[2]) + 1;
                }
            } catch (Exception ignored) {}
        }
        
        // Parse monthYear "April 2026" to "0426"
        String myCode = "";
        try {
            YearMonth ym = YearMonth.parse(monthYear, DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
            myCode = String.format("%02d%02d", ym.getMonthValue(), ym.getYear() % 100);
        } catch (Exception e) {
            myCode = LocalDate.now().format(DateTimeFormatter.ofPattern("MMyy"));
        }

        return String.format("TCC-%s-%03d", myCode, nextNum);
    }

    private static final long ACCOUNTS_CACHE_TTL_MS = 5 * 60 * 1000L;
    private volatile Map<String, String> cachedCodeToNameMap = Collections.emptyMap();
    private volatile long cachedCodeToNameAt = 0L;

    private Map<String, String> getAccountsCodeToNameMap() {
        long now = System.currentTimeMillis();
        Map<String, String> current = cachedCodeToNameMap;
        if (!current.isEmpty() && (now - cachedCodeToNameAt) < ACCOUNTS_CACHE_TTL_MS) {
            return current;
        }
        Map<String, String> fresh = new HashMap<>();
        String sql = "SELECT EmployeeCode, EmployeeName FROM dbo.Accounts WITH (NOLOCK)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                String code = rs.getString("EmployeeCode");
                String name = rs.getString("EmployeeName");
                if (code != null && name != null) {
                    fresh.put(code.trim().toLowerCase(), name.trim());
                }
            }
            if (!fresh.isEmpty()) {
                cachedCodeToNameMap = Collections.unmodifiableMap(fresh);
                cachedCodeToNameAt = now;
                return cachedCodeToNameMap;
            }
        } catch (SQLException e) {
            // fallback to previous cache
        }
        return current;
    }

    private void resolveRequesterNames(List<TccRequest> list) {
        if (list == null || list.isEmpty()) return;
        Map<String, String> codeToNameMap = getAccountsCodeToNameMap();
        for (TccRequest r : list) {
            if (r.getRequesterName() != null) {
                String code = r.getRequesterName().trim();
                String name = codeToNameMap.get(code.toLowerCase());
                if (name != null) {
                    r.setRequesterName(code + " - " + name);
                }
            }
        }
    }

    private void resolveRequesterName(TccRequest r) {
        if (r == null || r.getRequesterName() == null) return;
        String code = r.getRequesterName().trim();
        String cachedName = getAccountsCodeToNameMap().get(code.toLowerCase());
        if (cachedName != null) {
            r.setRequesterName(code + " - " + cachedName);
            return;
        }
        String sql = "SELECT EmployeeName FROM dbo.Accounts WITH (NOLOCK) WHERE EmployeeCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String name = rs.getString("EmployeeName");
                    if (name != null) {
                        r.setRequesterName(code + " - " + name.trim());
                    }
                }
            }
        } catch (SQLException ignored) {}
    }

    public List<TccFactoryCapacity> getCapacityConfigs() {
        return factoryCapacityRepository.findByIsActiveTrueOrderByFactoryNameAsc();
    }

    @Transactional
    public TccFactoryCapacity addCapacityConfig(TccFactoryCapacity config, String currentUser) {
        Optional<TccFactoryCapacity> existingOpt = factoryCapacityRepository.findByFactoryNameIgnoreCase(config.getFactoryName());
        if (existingOpt.isPresent()) {
            TccFactoryCapacity existing = existingOpt.get();
            if (existing.getIsActive() != null && existing.getIsActive()) {
                throw new com.trax.eco.exception.BadRequestException("Capacity config for this factory already exists.");
            }
            existing.setIsActive(true);
            existing.setMaxDailyRequests(config.getMaxDailyRequests());
            existing.setUpdatedBy(currentUser);
            return factoryCapacityRepository.save(existing);
        }
        config.setUpdatedBy(currentUser);
        return factoryCapacityRepository.save(config);
    }

    @Transactional
    public TccFactoryCapacity updateCapacityConfig(Long id, TccFactoryCapacity updated, String currentUser) {
        TccFactoryCapacity config = factoryCapacityRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Capacity config not found"));
        config.setMaxDailyRequests(updated.getMaxDailyRequests());
        config.setUpdatedBy(currentUser);
        return factoryCapacityRepository.save(config);
    }

    @Transactional
    public void deleteCapacityConfig(Long id, String currentUser) {
        TccFactoryCapacity config = factoryCapacityRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Capacity config not found"));
        config.setIsActive(false);
        config.setUpdatedBy(currentUser);
        factoryCapacityRepository.save(config);
    }

    public List<TccRequest> getQueuedRequests() {
        List<TccRequest> requests = requestRepository.findByQueueStatusOrderByCreatedAtDesc("Pending");
        resolveRequesterNames(requests);
        return requests;
    }

    @Transactional
    public TccRequest approveQueuedRequest(String requestId, String currentUser) {
        TccRequest request = requestRepository.findByRequestId(requestId)
            .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        request.setQueueStatus("Approved");
        request.setUpdatedBy(currentUser);
        return requestRepository.save(request);
    }

    @Transactional
    public TccRequest rescheduleQueuedRequest(String requestId, LocalDate newDate, String remarks, String currentUser) {
        TccRequest request = requestRepository.findByRequestId(requestId)
            .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        request.setCreatedAt(newDate.atStartOfDay());
        if (remarks != null && !remarks.trim().isEmpty()) {
            request.setRemarks(remarks);
        }
        request.setQueueStatus("Approved");
        request.setUpdatedBy(currentUser);
        return requestRepository.save(request);
    }

    @Transactional
    public TccRequest rejectQueuedRequest(String requestId, String remarks, String currentUser) {
        TccRequest request = requestRepository.findByRequestId(requestId)
            .orElseThrow(() -> new ResourceNotFoundException("Request not found"));
        request.setQueueStatus("Rejected");
        request.setStatus("Rejected");
        if (remarks != null && !remarks.trim().isEmpty()) {
            request.setRemarks(remarks);
        }
        request.setUpdatedBy(currentUser);
        return requestRepository.save(request);
    }

    public Map<String, Object> getCapacityUsage(String factory, LocalDate date) {
        Map<String, Object> usage = new HashMap<>();
        Optional<TccFactoryCapacity> capacityOpt = factoryCapacityRepository.findByFactoryNameIgnoreCaseAndIsActiveTrue(factory);
        if (capacityOpt.isPresent()) {
            long used = requestRepository.countActiveRequestsByFactoryAndDeliveryDate(factory, date);
            long max = capacityOpt.get().getMaxDailyRequests();
            usage.put("used", used);
            usage.put("max", max);
            usage.put("available", Math.max(0, max - used));
        } else {
            usage.put("used", 0);
            usage.put("max", -1);
            usage.put("available", -1);
        }
        return usage;
    }
}
