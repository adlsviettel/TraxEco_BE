package com.trax.eco.security;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Global Exception Handler — bắt tất cả lỗi, chỉ trả message chung cho client.
 * Stack trace chỉ ghi vào log server, KHÔNG bao giờ lộ ra ngoài.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger logger = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, String>> handleAllExceptions(Exception ex) {
        // Ghi log chi tiết ở server (chỉ admin mới xem được)
        logger.error("Internal error: {}", ex.getMessage(), ex);

        // Trả về client message chung — KHÔNG lộ chi tiết lỗi
        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "Đã xảy ra lỗi hệ thống. Vui lòng liên hệ quản trị viên."));
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<Map<String, String>> handleBadCredentialsException(BadCredentialsException ex) {
        logger.warn("Login failed: {}", ex.getMessage());
        return ResponseEntity
                .status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Tài khoản hoặc mật khẩu không chính xác. Vui lòng kiểm tra lại."));
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<Map<String, String>> handleRuntimeException(RuntimeException ex) {
        logger.error("Runtime error: {}", ex.getMessage(), ex);

        // Cho phép một số RuntimeException trả message cụ thể (như Unauthorized)
        if (ex.getMessage() != null && ex.getMessage().contains("Unauthorized")) {
            return ResponseEntity
                    .status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại."));
        }

        return ResponseEntity
                .status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Map.of("error", "Đã xảy ra lỗi. Vui lòng thử lại sau."));
    }
}
