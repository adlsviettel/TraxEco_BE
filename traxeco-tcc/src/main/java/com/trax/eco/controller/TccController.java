package com.trax.eco.controller;

import com.trax.eco.dto.request.TccCreateRequest;
import com.trax.eco.dto.request.TccUpdateProgressRequest;
import com.trax.eco.dto.request.TccImportRequest;
import com.trax.eco.dto.response.TccAnalyticsResponse;
import com.trax.eco.entity.TccRequest;
import com.trax.eco.entity.TccMachineTemplate;
import com.trax.eco.entity.TccFactoryCapacity;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;
import com.trax.eco.service.TccService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/tcc")
@RequiredArgsConstructor
@CrossOrigin(origins = "*", maxAge = 3600)
public class TccController {

    private final TccService tccService;
    private final org.springframework.messaging.simp.SimpMessagingTemplate messagingTemplate;
    private final DataSource dataSource;

    @jakarta.annotation.PostConstruct
    public void initDatabase() {
        String createAuditTable = "IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='tcc_audit_logs' AND xtype='U') " +
                "CREATE TABLE dbo.tcc_audit_logs (" +
                "    id INT IDENTITY(1,1) PRIMARY KEY," +
                "    request_id VARCHAR(50) NOT NULL," +
                "    user_name NVARCHAR(100) NOT NULL," +
                "    action_type NVARCHAR(50) NOT NULL," +
                "    details NVARCHAR(MAX) NOT NULL," +
                "    created_at DATETIME DEFAULT GETDATE()" +
                ")";
        String createCommentTable = "IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='tcc_comments' AND xtype='U') " +
                "CREATE TABLE dbo.tcc_comments (" +
                "    id INT IDENTITY(1,1) PRIMARY KEY," +
                "    request_id VARCHAR(50) NOT NULL," +
                "    author_code VARCHAR(50) NOT NULL," +
                "    author_name NVARCHAR(100) NOT NULL," +
                "    content NVARCHAR(MAX) NOT NULL," +
                "    attachments NVARCHAR(MAX) NULL," +
                "    is_pinned BIT DEFAULT 0," +
                "    created_at DATETIME DEFAULT GETDATE()" +
                ")";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement psAudit = conn.prepareStatement(createAuditTable);
             PreparedStatement psComment = conn.prepareStatement(createCommentTable)) {
            psAudit.executeUpdate();
            psComment.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    private void recordAuditLog(String requestId, String userName, String actionType, String details) {
        String sql = "INSERT INTO dbo.tcc_audit_logs (request_id, user_name, action_type, details) VALUES (?, ?, ?, ?)";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, requestId);
            ps.setString(2, userName);
            ps.setString(3, actionType);
            ps.setString(4, details);
            ps.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    private String buildChangeDetails(TccRequest oldReq, TccRequest newReq) {
        List<String> changes = new ArrayList<>();
        if (!java.util.Objects.equals(oldReq.getStatus(), newReq.getStatus())) {
            changes.add("Trạng thái: " + oldReq.getStatus() + " → " + newReq.getStatus());
        }
        if (!java.util.Objects.equals(oldReq.getExpectedDeliveryDate(), newReq.getExpectedDeliveryDate())) {
            changes.add("Ngày giao dự kiến: " + oldReq.getExpectedDeliveryDate() + " → " + newReq.getExpectedDeliveryDate());
        }
        if (!java.util.Objects.equals(oldReq.getConfirmDeliveryDate(), newReq.getConfirmDeliveryDate())) {
            changes.add("Ngày giao xác nhận: " + oldReq.getConfirmDeliveryDate() + " → " + newReq.getConfirmDeliveryDate());
        }
        if (!java.util.Objects.equals(oldReq.getFabricDeliveryDate(), newReq.getFabricDeliveryDate())) {
            changes.add("Fabric Delivery Date: " + oldReq.getFabricDeliveryDate() + " → " + newReq.getFabricDeliveryDate());
        }
        if (!java.util.Objects.equals(oldReq.getPaperPatternDeliveryDate(), newReq.getPaperPatternDeliveryDate())) {
            changes.add("Paper Pattern Delivery Date: " + oldReq.getPaperPatternDeliveryDate() + " → " + newReq.getPaperPatternDeliveryDate());
        }
        if (!java.util.Objects.equals(oldReq.getTrimDeliveryDate(), newReq.getTrimDeliveryDate())) {
            changes.add("Trim Delivery Date: " + oldReq.getTrimDeliveryDate() + " → " + newReq.getTrimDeliveryDate());
        }
        if (!java.util.Objects.equals(oldReq.getSampleSketchDeliveryDate(), newReq.getSampleSketchDeliveryDate())) {
            changes.add("Sample/Sketch Delivery Date: " + oldReq.getSampleSketchDeliveryDate() + " → " + newReq.getSampleSketchDeliveryDate());
        }
        if (!java.util.Objects.equals(oldReq.getMaterialReceivedDate(), newReq.getMaterialReceivedDate())) {
            changes.add("Ngày nhận nguyên vật liệu: " + oldReq.getMaterialReceivedDate() + " → " + newReq.getMaterialReceivedDate());
        }
        if (!java.util.Objects.equals(oldReq.getStartDate(), newReq.getStartDate())) {
            changes.add("Ngày bắt đầu: " + oldReq.getStartDate() + " → " + newReq.getStartDate());
        }
        if (!java.util.Objects.equals(oldReq.getFinishedDate(), newReq.getFinishedDate())) {
            changes.add("Ngày hoàn thành: " + oldReq.getFinishedDate() + " → " + newReq.getFinishedDate());
        }
        if (!java.util.Objects.equals(oldReq.getReleasedDate(), newReq.getReleasedDate())) {
            changes.add("Ngày bàn giao: " + oldReq.getReleasedDate() + " → " + newReq.getReleasedDate());
        }
        if (!java.util.Objects.equals(oldReq.getConfirmStatus(), newReq.getConfirmStatus())) {
            changes.add("Trạng thái xác nhận: " + oldReq.getConfirmStatus() + " → " + newReq.getConfirmStatus());
        }
        if (!java.util.Objects.equals(oldReq.getRemarks(), newReq.getRemarks())) {
            changes.add("Ghi chú: " + oldReq.getRemarks() + " → " + newReq.getRemarks());
        }
        if (changes.isEmpty()) {
            return "Cập nhật thông tin yêu cầu";
        }
        return String.join("; ", changes);
    }

    @GetMapping("/metadata")
    public ResponseEntity<ApiResponse<Map<String, List<String>>>> getMetadata() {
        return ResponseEntity.ok(ApiResponse.success(tccService.getMetadata()));
    }

    @GetMapping("/machines")
    public ResponseEntity<ApiResponse<List<TccMachineTemplate>>> getMachineTemplates() {
        return ResponseEntity.ok(ApiResponse.success(tccService.getMachineTemplates()));
    }

    @GetMapping("/lead-times")
    public ResponseEntity<ApiResponse<List<com.trax.eco.dto.response.TccLeadTimeConfigResponse>>> getLeadTimeConfigs() {
        return ResponseEntity.ok(ApiResponse.success(tccService.getLeadTimeConfigs()));
    }

    @PostMapping("/metadata/{category}")
    public ResponseEntity<ApiResponse<com.trax.eco.entity.TccMetadata>> addMetadata(
            @PathVariable("category") String category,
            @RequestBody Map<String, String> payload) {
        return ResponseEntity.ok(ApiResponse.success(tccService.addMetadata(category, payload.get("value"))));
    }

    @PutMapping("/metadata/{category}/{oldValue}")
    public ResponseEntity<ApiResponse<com.trax.eco.entity.TccMetadata>> updateMetadata(
            @PathVariable("category") String category,
            @PathVariable("oldValue") String oldValue,
            @RequestBody Map<String, String> payload) {
        return ResponseEntity.ok(ApiResponse.success(tccService.updateMetadata(category, oldValue, payload.get("value"))));
    }

    @DeleteMapping("/metadata/{category}/{value}")
    public ResponseEntity<ApiResponse<Void>> deleteMetadata(
            @PathVariable("category") String category,
            @PathVariable("value") String value) {
        tccService.deleteMetadata(category, value);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/lead-times")
    public ResponseEntity<ApiResponse<com.trax.eco.dto.response.TccLeadTimeConfigResponse>> createLeadTimeConfig(
            @RequestBody com.trax.eco.dto.response.TccLeadTimeConfigResponse config) {
        return ResponseEntity.ok(ApiResponse.success(tccService.addLeadTimeConfig(config)));
    }

    @PutMapping("/lead-times/{id}")
    public ResponseEntity<ApiResponse<com.trax.eco.dto.response.TccLeadTimeConfigResponse>> updateLeadTimeConfig(
            @PathVariable("id") Long id,
            @RequestBody com.trax.eco.dto.response.TccLeadTimeConfigResponse config) {
        return ResponseEntity.ok(ApiResponse.success(tccService.updateLeadTimeConfig(id, config)));
    }

    @DeleteMapping("/lead-times/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteLeadTimeConfig(@PathVariable("id") Long id) {
        tccService.deleteLeadTimeConfig(id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/machines")
    public ResponseEntity<ApiResponse<TccMachineTemplate>> createMachineTemplate(
            @RequestBody TccMachineTemplate template) {
        return ResponseEntity.ok(ApiResponse.success(tccService.createMachineTemplate(template)));
    }

    @PutMapping("/machines/{id}")
    public ResponseEntity<ApiResponse<TccMachineTemplate>> updateMachineTemplate(
            @PathVariable("id") Long id,
            @RequestBody TccMachineTemplate template) {
        return ResponseEntity.ok(ApiResponse.success(tccService.updateMachineTemplate(id, template)));
    }

    @DeleteMapping("/machines/{id}")
    public ResponseEntity<ApiResponse<Void>> deleteMachineTemplate(@PathVariable("id") Long id) {
        tccService.deleteMachineTemplate(id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @GetMapping("/requests")
    public ResponseEntity<ApiResponse<List<TccRequest>>> getRequests(
            @RequestParam(name = "customer", required = false) String customer,
            @RequestParam(name = "factory", required = false) String factory,
            @RequestParam(name = "season", required = false) String season,
            @RequestParam(name = "status", required = false) String status,
            @RequestParam(name = "fromDate", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate fromDate,
            @RequestParam(name = "toDate", required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate toDate) {
        return ResponseEntity.ok(ApiResponse.success(tccService.getRequests(customer, factory, season, status, fromDate, toDate)));
    }

    @PostMapping("/requests")
    public ResponseEntity<ApiResponse<TccRequest>> createRequest(
            @RequestBody TccCreateRequest request,
            @CurrentUser UserDetailsImpl user) {
        TccRequest result = tccService.createRequest(request, user.getEmployeeName());
        recordAuditLog(result.getRequestId(), user.getEmployeeName(), "CREATE", "Khởi tạo yêu cầu rập mới: " + result.getRequestId());
        messagingTemplate.convertAndSend("/topic/tcc-updates", "CREATE");
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @PatchMapping("/requests/{requestId}/fabric-delivery-date")
    public ResponseEntity<ApiResponse<TccRequest>> updateFabricDeliveryDate(
            @PathVariable("requestId") String requestId,
            @RequestBody Map<String, String> payload,
            @CurrentUser UserDetailsImpl user) {
        LocalDate date = LocalDate.parse(payload.get("date"));
        TccRequest result = tccService.updateFabricDeliveryDate(requestId, date, user.getEmployeeName());
        recordAuditLog(requestId, user.getEmployeeName(), "UPDATE_DATE", "Cập nhật ngày gửi vải: " + date);
        messagingTemplate.convertAndSend("/topic/tcc-updates", "UPDATE_FABRIC_DELIVERY");
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @PutMapping("/requests/{requestId}/progress")
    public ResponseEntity<ApiResponse<TccRequest>> updateProgress(
            @PathVariable("requestId") String requestId,
            @RequestBody TccUpdateProgressRequest request,
            @CurrentUser UserDetailsImpl user) {
        TccRequest oldRequest = tccService.getRequestById(requestId);
        TccRequest result = tccService.updateProgress(requestId, request, user.getEmployeeName());
        String changeDetails = buildChangeDetails(oldRequest, result);
        recordAuditLog(requestId, user.getEmployeeName(), "UPDATE_PROGRESS", changeDetails);
        messagingTemplate.convertAndSend("/topic/tcc-updates", "UPDATE_PROGRESS");
        return ResponseEntity.ok(ApiResponse.success(result));
    }

    @DeleteMapping("/requests/{requestId}")
    public ResponseEntity<ApiResponse<Void>> deleteRequest(
            @PathVariable("requestId") String requestId,
            @CurrentUser UserDetailsImpl user) {
        tccService.deleteRequest(requestId);
        recordAuditLog(requestId, user.getEmployeeName(), "DELETE", "Xóa yêu cầu rập: " + requestId);
        messagingTemplate.convertAndSend("/topic/tcc-updates", "DELETE");
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PostMapping("/requests/import")
    public ResponseEntity<ApiResponse<Void>> importRequests(
            @RequestBody List<TccImportRequest> requests,
            @CurrentUser UserDetailsImpl user) {
        tccService.importRequests(requests, user.getEmployeeName());
        messagingTemplate.convertAndSend("/topic/tcc-updates", "IMPORT");
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @GetMapping("/analytics")
    public ResponseEntity<ApiResponse<TccAnalyticsResponse>> getAnalytics() {
        return ResponseEntity.ok(ApiResponse.success(tccService.getAnalytics()));
    }

    @GetMapping("/notifications/read")
    public ResponseEntity<ApiResponse<List<String>>> getReadNotifications(@CurrentUser UserDetailsImpl user) {
        String empCode = user.getUsername();
        List<String> readNotifIds = new ArrayList<>();
        String sql = "SELECT NotificationId FROM dbo.TccNotificationReads WHERE EmployeeCode = ?";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, empCode);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    readNotifIds.add(rs.getString("NotificationId"));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to fetch read notifications", e);
        }
        return ResponseEntity.ok(ApiResponse.success(readNotifIds));
    }

    @PostMapping("/notifications/read")
    public ResponseEntity<ApiResponse<String>> markAsRead(
            @RequestBody Map<String, String> body,
            @CurrentUser UserDetailsImpl user) {
        String empCode = user.getUsername();
        String notifId = body.get("notificationId");
        if (notifId == null || notifId.trim().isEmpty()) {
            throw new IllegalArgumentException("Notification ID is required");
        }

        String sql = "IF NOT EXISTS (SELECT 1 FROM dbo.TccNotificationReads WHERE EmployeeCode = ? AND NotificationId = ?) " +
                     "INSERT INTO dbo.TccNotificationReads (EmployeeCode, NotificationId) VALUES (?, ?)";

        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, empCode);
            ps.setString(2, notifId);
            ps.setString(3, empCode);
            ps.setString(4, notifId);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to mark notification as read", e);
        }
        return ResponseEntity.ok(ApiResponse.success("success"));
    }

    @PostMapping("/notifications/read-all")
    public ResponseEntity<ApiResponse<String>> markAllRead(
            @RequestBody Map<String, List<String>> body,
            @CurrentUser UserDetailsImpl user) {
        String empCode = user.getUsername();
        List<String> notifIds = body.get("notificationIds");
        if (notifIds == null || notifIds.isEmpty()) {
            return ResponseEntity.ok(ApiResponse.success("empty"));
        }

        String sql = "IF NOT EXISTS (SELECT 1 FROM dbo.TccNotificationReads WHERE EmployeeCode = ? AND NotificationId = ?) " +
                     "INSERT INTO dbo.TccNotificationReads (EmployeeCode, NotificationId) VALUES (?, ?)";

        try (Connection conn = dataSource.getConnection()) {
            conn.setAutoCommit(false);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (String notifId : notifIds) {
                    ps.setString(1, empCode);
                    ps.setString(2, notifId);
                    ps.setString(3, empCode);
                    ps.setString(4, notifId);
                    ps.addBatch();
                }
                ps.executeBatch();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to mark all notifications as read", e);
        }
        return ResponseEntity.ok(ApiResponse.success("success"));
    }

    @PostMapping("/notifications/reset-unread")
    public ResponseEntity<ApiResponse<String>> resetUnread(@CurrentUser UserDetailsImpl user) {
        String empCode = user.getUsername();
        String sql = "DELETE FROM dbo.TccNotificationReads WHERE EmployeeCode = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, empCode);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("Failed to reset notifications", e);
        }
        return ResponseEntity.ok(ApiResponse.success("success"));
    }

    @GetMapping("/requests/{requestId}/audit-logs")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getAuditLogs(
            @PathVariable("requestId") String requestId) {
        List<Map<String, Object>> logs = new ArrayList<>();
        String sql = "SELECT user_name, action_type, details, created_at FROM dbo.tcc_audit_logs WHERE request_id = ? ORDER BY created_at DESC";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    java.util.LinkedHashMap<String, Object> log = new java.util.LinkedHashMap<>();
                    log.put("userName", rs.getString("user_name"));
                    log.put("actionType", rs.getString("action_type"));
                    log.put("details", rs.getString("details"));
                    log.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
                    logs.add(log);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to fetch audit logs", e);
        }
        return ResponseEntity.ok(ApiResponse.success(logs));
    }

    @GetMapping("/requests/{requestId}/comments")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getComments(
            @PathVariable("requestId") String requestId) {
        List<Map<String, Object>> comments = new ArrayList<>();
        String sql = "SELECT id, request_id, author_code, author_name, content, attachments, is_pinned, created_at " +
                     "FROM dbo.tcc_comments WHERE request_id = ? ORDER BY is_pinned DESC, created_at ASC";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, requestId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    java.util.LinkedHashMap<String, Object> comment = new java.util.LinkedHashMap<>();
                    comment.put("id", rs.getInt("id"));
                    comment.put("requestId", rs.getString("request_id"));
                    comment.put("authorCode", rs.getString("author_code"));
                    comment.put("authorName", rs.getString("author_name"));
                    comment.put("content", rs.getString("content"));
                    comment.put("attachments", rs.getString("attachments"));
                    comment.put("isPinned", rs.getBoolean("is_pinned"));
                    comment.put("createdAt", rs.getTimestamp("created_at").toInstant().toString());
                    comments.add(comment);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to fetch comments", e);
        }
        return ResponseEntity.ok(ApiResponse.success(comments));
    }

    @PostMapping("/requests/{requestId}/comments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> addComment(
            @PathVariable("requestId") String requestId,
            @RequestBody Map<String, String> payload,
            @CurrentUser UserDetailsImpl user) {
        String content = payload.get("content");
        String attachments = payload.get("attachments");
        if (content == null || content.trim().isEmpty()) {
            throw new IllegalArgumentException("Content cannot be empty");
        }

        String sql = "INSERT INTO dbo.tcc_comments (request_id, author_code, author_name, content, attachments, is_pinned) " +
                     "VALUES (?, ?, ?, ?, ?, 0)";
        
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, requestId);
            ps.setString(2, user.getUsername());
            ps.setString(3, user.getEmployeeName());
            ps.setString(4, content);
            ps.setString(5, attachments);
            ps.executeUpdate();
            
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    int id = rs.getInt(1);
                    java.util.LinkedHashMap<String, Object> result = new java.util.LinkedHashMap<>();
                    result.put("id", id);
                    result.put("requestId", requestId);
                    result.put("authorCode", user.getUsername());
                    result.put("authorName", user.getEmployeeName());
                    result.put("content", content);
                    result.put("attachments", attachments);
                    result.put("isPinned", false);
                    result.put("createdAt", java.time.Instant.now().toString());
                    
                    messagingTemplate.convertAndSend("/topic/tcc-updates", "COMMENT_ADD");
                    return ResponseEntity.ok(ApiResponse.success(result));
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to add comment", e);
        }
        throw new RuntimeException("Failed to retrieve comment ID");
    }

    @PutMapping("/comments/{commentId}/pin")
    public ResponseEntity<ApiResponse<Void>> togglePinComment(
            @PathVariable("commentId") Integer commentId,
            @RequestBody Map<String, Boolean> payload) {
        Boolean pin = payload.get("pinned");
        if (pin == null) pin = false;
        
        String sql = "UPDATE dbo.tcc_comments SET is_pinned = ? WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, pin);
            ps.setInt(2, commentId);
            ps.executeUpdate();
            messagingTemplate.convertAndSend("/topic/tcc-updates", "COMMENT_PIN");
        } catch (SQLException e) {
            throw new RuntimeException("Failed to pin/unpin comment", e);
        }
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @DeleteMapping("/comments/{commentId}")
    public ResponseEntity<ApiResponse<Void>> deleteComment(
            @PathVariable("commentId") Integer commentId) {
        String sql = "DELETE FROM dbo.tcc_comments WHERE id = ?";
        try (Connection conn = dataSource.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, commentId);
            ps.executeUpdate();
            messagingTemplate.convertAndSend("/topic/tcc-updates", "COMMENT_DELETE");
        } catch (SQLException e) {
            throw new RuntimeException("Failed to delete comment", e);
        }
        return ResponseEntity.ok(ApiResponse.success(null));
    }
    // --- Capacity Config Endpoints ---

    @GetMapping("/capacity")
    public ResponseEntity<ApiResponse<List<TccFactoryCapacity>>> getCapacityConfigs() {
        return ResponseEntity.ok(ApiResponse.success(tccService.getCapacityConfigs()));
    }

    @PostMapping("/capacity")
    public ResponseEntity<ApiResponse<TccFactoryCapacity>> addCapacityConfig(
            @RequestBody TccFactoryCapacity config,
            @CurrentUser UserDetailsImpl userDetails) {
        String username = userDetails != null ? userDetails.getUsername() : "system";
        return ResponseEntity.ok(ApiResponse.success(tccService.addCapacityConfig(config, username)));
    }

    @PutMapping("/capacity/{id}")
    public ResponseEntity<ApiResponse<TccFactoryCapacity>> updateCapacityConfig(
            @PathVariable Long id,
            @RequestBody TccFactoryCapacity config,
            @CurrentUser UserDetailsImpl userDetails) {
        String username = userDetails != null ? userDetails.getUsername() : "system";
        return ResponseEntity.ok(ApiResponse.success(tccService.updateCapacityConfig(id, config, username)));
    }

    @DeleteMapping("/capacity/{id}")
    public ResponseEntity<ApiResponse<String>> deleteCapacityConfig(
            @PathVariable Long id,
            @CurrentUser UserDetailsImpl userDetails) {
        String username = userDetails != null ? userDetails.getUsername() : "system";
        tccService.deleteCapacityConfig(id, username);
        return ResponseEntity.ok(ApiResponse.success("Deleted capacity config"));
    }

    @GetMapping("/capacity/usage")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCapacityUsage(
            @RequestParam String factory,
            @RequestParam @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) LocalDate date) {
        return ResponseEntity.ok(ApiResponse.success(tccService.getCapacityUsage(factory, date)));
    }

    // --- Queue Management Endpoints ---

    @GetMapping("/queue")
    public ResponseEntity<ApiResponse<List<TccRequest>>> getQueuedRequests() {
        return ResponseEntity.ok(ApiResponse.success(tccService.getQueuedRequests()));
    }

    @PostMapping("/queue/{requestId}/approve")
    public ResponseEntity<ApiResponse<TccRequest>> approveQueuedRequest(
            @PathVariable("requestId") String requestId,
            @CurrentUser UserDetailsImpl userDetails) {
        String username = userDetails != null ? userDetails.getUsername() : "system";
        TccRequest request = tccService.approveQueuedRequest(requestId, username);
        messagingTemplate.convertAndSend("/topic/tcc-updates", "QUEUE_APPROVE");
        return ResponseEntity.ok(ApiResponse.success(request));
    }

    @PostMapping("/queue/{requestId}/reschedule")
    public ResponseEntity<ApiResponse<TccRequest>> rescheduleQueuedRequest(
            @PathVariable("requestId") String requestId,
            @RequestBody Map<String, String> payload,
            @CurrentUser UserDetailsImpl userDetails) {
        String username = userDetails != null ? userDetails.getUsername() : "system";
        LocalDate newDate = LocalDate.parse(payload.get("newDate"));
        String remarks = payload.get("remarks");
        TccRequest request = tccService.rescheduleQueuedRequest(requestId, newDate, remarks, username);
        messagingTemplate.convertAndSend("/topic/tcc-updates", "QUEUE_RESCHEDULE");
        return ResponseEntity.ok(ApiResponse.success(request));
    }

    @PostMapping("/queue/{requestId}/reject")
    public ResponseEntity<ApiResponse<TccRequest>> rejectQueuedRequest(
            @PathVariable("requestId") String requestId,
            @RequestBody(required = false) Map<String, String> payload,
            @CurrentUser UserDetailsImpl userDetails) {
        String username = userDetails != null ? userDetails.getUsername() : "system";
        String remarks = payload != null ? payload.get("remarks") : null;
        TccRequest request = tccService.rejectQueuedRequest(requestId, remarks, username);
        messagingTemplate.convertAndSend("/topic/tcc-updates", "QUEUE_REJECT");
        return ResponseEntity.ok(ApiResponse.success(request));
    }
}
