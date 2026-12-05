package com.trax.eco.factoryapi.controller;

import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.trax.eco.factoryapi.client.FaAuthException;
import com.trax.eco.factoryapi.client.FaConfigException;
import com.trax.eco.factoryapi.client.FaUpstreamException;
import com.trax.eco.factoryapi.security.FaAccess.FaForbiddenException;
import com.trax.eco.factoryapi.service.FaSyncService;
import com.trax.eco.factoryapi.service.FaSyncService.FaSyncBusyException;
import com.trax.eco.payload.response.ApiResponse;

/**
 * Xử lý lỗi riêng cho module Factory API (ưu tiên cao hơn GlobalExceptionHandler dùng chung).
 * QUAN TRỌNG: lỗi 401/403 từ adidas được trả về 502 — nếu trả 401, frontend TraxEco sẽ tưởng
 * phiên đăng nhập hết hạn và tự logout người dùng.
 */
@RestControllerAdvice(basePackages = "com.trax.eco.factoryapi")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class FaExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(FaExceptionHandler.class);
    private final ObjectMapper mapper;

    public FaExceptionHandler(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @ExceptionHandler(FaAuthException.class)
    public ResponseEntity<ApiResponse<Object>> authError(FaAuthException e) {
        log.warn("[FactoryAPI] Auth error (HTTP {}): {}", e.getStatus(), e.getMessage());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("upstreamStatus", e.getStatus());
        data.put("errorCode", e.getErrorCode());
        data.put("upstreamBody", parse(e.getRawBody()));
        return body(502, "Không thể xác thực kết nối với hệ thống adidas. Vui lòng báo bộ phận IT kiểm tra.", data);
    }

    @ExceptionHandler(FaUpstreamException.class)
    public ResponseEntity<ApiResponse<Object>> upstream(FaUpstreamException e) {
        log.warn("[FactoryAPI] Upstream error (HTTP {}): {}", e.getStatus(), e.getBody());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("upstreamStatus", e.getStatus());
        data.put("upstreamBody", parse(e.getBody()));
        String msg = switch (e.getStatus()) {
            case 401 -> "Kết nối với hệ thống adidas tạm thời bị gián đoạn. Vui lòng báo bộ phận IT kiểm tra.";
            case 403 -> "Tài liệu này chưa được adidas mở quyền tải về cho nhà máy. Vui lòng liên hệ bộ phận IT.";
            case 404 -> "Không tìm thấy tài liệu hoặc đơn hàng này trên hệ thống adidas.";
            case 409 -> "Dữ liệu trên hệ thống adidas đang được xử lý. Vui lòng thử lại sau ít phút.";
            default -> "Hệ thống adidas hiện chưa phản hồi được yêu cầu. Vui lòng thử lại sau ít phút.";
        };
        return body(502, msg, data);
    }

    @ExceptionHandler(ResourceAccessException.class)
    public ResponseEntity<ApiResponse<Object>> unreachable(ResourceAccessException e) {
        log.warn("[FactoryAPI] Unreachable: {}", FaSyncService.rootMessage(e));
        return body(502, "Không thể kết nối tới hệ thống adidas. Vui lòng thử lại sau ít phút.", null);
    }

    @ExceptionHandler(FaConfigException.class)
    public ResponseEntity<ApiResponse<Object>> config(FaConfigException e) {
        log.warn("[FactoryAPI] Config error: {}", e.getMessage());
        return body(503, "Hệ thống TechPack chưa được cấu hình đầy đủ. Vui lòng liên hệ bộ phận IT.", null);
    }

    @ExceptionHandler(FaForbiddenException.class)
    public ResponseEntity<ApiResponse<Object>> forbidden(FaForbiddenException e) {
        return body(403, e.getMessage(), null);
    }

    @ExceptionHandler(FaSyncBusyException.class)
    public ResponseEntity<ApiResponse<Object>> busy(FaSyncBusyException e) {
        return body(409, e.getMessage(), null);
    }

    @ExceptionHandler({ IllegalArgumentException.class, MethodArgumentTypeMismatchException.class,
            MissingServletRequestParameterException.class, java.time.format.DateTimeParseException.class })
    public ResponseEntity<ApiResponse<Object>> badRequest(Exception e) {
        return body(400, e.getMessage(), null);
    }

    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    public ResponseEntity<ApiResponse<Object>> db(org.springframework.dao.DataAccessException e) {
        log.error("[FactoryAPI] DB error", e);
        return body(500, "Hệ thống đang gặp sự cố tạm thời khi đọc dữ liệu. Vui lòng thử lại sau.", null);
    }

    private ResponseEntity<ApiResponse<Object>> body(int status, String message, Object data) {
        return ResponseEntity.status(status)
                .body(ApiResponse.<Object>builder().code(status).message(message).data(data).build());
    }

    private Object parse(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            return mapper.readTree(body);
        } catch (Exception ex) {
            return body.length() > 2000 ? body.substring(0, 2000) + "..." : body;
        }
    }
}
