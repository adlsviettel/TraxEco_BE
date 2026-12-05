package com.trax.eco.factoryapi.controller;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.trax.eco.factoryapi.client.FaAuthException;
import com.trax.eco.factoryapi.client.FaAuthHeaderProvider;
import com.trax.eco.factoryapi.client.FaUpstreamException;
import com.trax.eco.factoryapi.client.FactoryApiClient;
import com.trax.eco.factoryapi.client.FactoryApiClient.TechSpecQuery;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.config.FactoryApiProperties.AuthType;
import com.trax.eco.factoryapi.repository.FaSchemaInitializer;
import com.trax.eco.factoryapi.repository.FaSyncRepository;
import com.trax.eco.factoryapi.repository.FaSyncRepository.SyncConfig;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository;
import com.trax.eco.factoryapi.security.FaAccess;
import com.trax.eco.factoryapi.service.FaSyncScheduler;
import com.trax.eco.factoryapi.service.FaSyncService;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;

/** Trang "Đồng bộ dữ liệu": trạng thái, lịch chạy, chạy tay, backfill, nhật ký. */
@RestController
@RequestMapping("/api/factory-api/sync")
public class FaSyncController {

    private final FaSyncService sync;
    private final FaSyncScheduler scheduler;
    private final FaSyncRepository syncRepo;
    private final FaTechSpecRepository specRepo;
    private final FaSchemaInitializer schema;
    private final FaAccess access;
    private final FactoryApiProperties props;
    private final FactoryApiClient client;
    private final FaAuthHeaderProvider auth;

    public FaSyncController(FaSyncService sync, FaSyncScheduler scheduler, FaSyncRepository syncRepo,
            FaTechSpecRepository specRepo, FaSchemaInitializer schema, FaAccess access, FactoryApiProperties props,
            FactoryApiClient client, FaAuthHeaderProvider auth) {
        this.sync = sync;
        this.scheduler = scheduler;
        this.syncRepo = syncRepo;
        this.specRepo = specRepo;
        this.schema = schema;
        this.access = access;
        this.props = props;
        this.client = client;
        this.auth = auth;
    }

    @GetMapping("/status")
    public ApiResponse<Map<String, Object>> status(@CurrentUser UserDetailsImpl user) {
        access.requireViewAny(user, FaAccess.ALL_PAGES);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("schemaReady", schema.isReady());
        m.put("canManage", access.canManageSync(user));
        m.put("canExport", access.canExport(user));
        m.put("running", sync.isRunning());
        m.put("currentLogId", sync.currentLogId());
        m.put("config", syncRepo.getConfig());
        m.put("zone", scheduler.zone().getId());
        m.put("nextRuns", scheduler.nextRuns());
        m.put("lastLog", syncRepo.lastLog());
        m.put("lastSuccess", syncRepo.lastSuccess());
        m.put("summary", specRepo.summary());
        Map<String, Object> conn = new LinkedHashMap<>();
        conn.put("baseUrl", props.baseUrl());
        conn.put("mode", props.isMock() ? "MOCK" : "LIVE");
        conn.put("authType", props.auth().type().name());
        conn.put("arrayParamStyle", props.arrayParamStyle().name());
        conn.put("allowDispatch", props.allowDispatch());
        conn.put("hasTokenUrl", props.auth().tokenUrl() != null && !props.auth().tokenUrl().isBlank());
        conn.put("hasScope", (props.auth().scope() != null && !props.auth().scope().isBlank())
                || (props.auth().resource() != null && !props.auth().resource().isBlank()));
        conn.put("extraHeaderCount", props.extraHeaders().size());
        m.put("connection", conn);
        return ApiResponse.success(m);
    }

    public record ConfigRequest(Boolean enabled, String scheduleTimes, Integer intervalMinutes, Integer windowHours, Integer pageSize) {
    }

    @PutMapping("/config")
    public ApiResponse<SyncConfig> saveConfig(@RequestBody ConfigRequest req, @CurrentUser UserDetailsImpl user) {
        access.requireManageSync(user);
        SyncConfig cur = syncRepo.getConfig();
        boolean enabled = req.enabled() != null ? req.enabled() : cur.enabled();
        List<LocalTime> times = FaSyncScheduler.parseTimes(req.scheduleTimes() != null ? req.scheduleTimes() : cur.scheduleTimes());
        int iv = req.intervalMinutes() != null ? req.intervalMinutes() : cur.intervalMinutes();
        if (iv < 0 || (iv > 0 && iv < 15) || iv > 720) {
            throw new IllegalArgumentException("Chu kỳ đồng bộ phải là 0 (tắt) hoặc từ 15 đến 720 phút");
        }
        if (enabled && times.isEmpty() && iv == 0) {
            throw new IllegalArgumentException("Cần ít nhất 1 mốc giờ hoặc chu kỳ lặp khi bật tự động đồng bộ");
        }
        int wh = req.windowHours() != null ? req.windowHours() : cur.windowHours();
        int ps = req.pageSize() != null ? req.pageSize() : cur.pageSize();
        if (wh < 1 || wh > 24 * 31) throw new IllegalArgumentException("Khoảng lấy dữ liệu phải từ 1 đến 744 giờ");
        if (ps < 1 || ps > 100) throw new IllegalArgumentException("Số bản ghi mỗi lần gọi phải từ 1 đến 100 (giới hạn adidas)");
        syncRepo.saveConfig(enabled, FaSyncScheduler.formatTimes(times), iv, wh, ps, FaAccess.who(user));
        scheduler.reload();
        return ApiResponse.success("Đã lưu cấu hình đồng bộ", syncRepo.getConfig());
    }

    @PostMapping("/run")
    public ApiResponse<Map<String, Object>> run(@CurrentUser UserDetailsImpl user) {
        access.requireManageSync(user);
        long id = sync.startManual(FaAccess.who(user));
        return ApiResponse.success("Đã bắt đầu đồng bộ", Map.of("logId", id));
    }

    public record BackfillRequest(String from, String to) {
    }

    @PostMapping("/backfill")
    public ApiResponse<Map<String, Object>> backfill(@RequestBody BackfillRequest req, @CurrentUser UserDetailsImpl user) {
        access.requireManageSync(user);
        long id = sync.startBackfill(LocalDate.parse(req.from()), LocalDate.parse(req.to()), FaAccess.who(user));
        return ApiResponse.success("Đã bắt đầu lấy dữ liệu cũ", Map.of("logId", id));
    }

    @GetMapping("/logs")
    public ApiResponse<Map<String, Object>> logs(@RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size, @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SYNC);
        int s = Math.max(1, Math.min(100, size));
        var r = syncRepo.listLogs(Math.max(0, page), s);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", r.total());
        m.put("items", r.items());
        return ApiResponse.success(m);
    }

    @GetMapping("/logs/{id}")
    public ApiResponse<Map<String, Object>> logDetail(@org.springframework.web.bind.annotation.PathVariable long id,
            @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SYNC);
        Map<String, Object> item = syncRepo.findLogById(id);
        if (item == null) {
            throw new IllegalArgumentException("Không tìm thấy nhật ký đồng bộ #" + id);
        }
        return ApiResponse.success(item);
    }

    /**
     * Kiểm tra kết nối 2 bước:
     *   1. (Nếu OAuth2) Lấy access_token mới từ Token URL
     *   2. Gọi thử GET /tech-specs?limit=1 tới Base URL
     */
    @GetMapping("/ping")
    public ApiResponse<Map<String, Object>> ping(@CurrentUser UserDetailsImpl user) {
        access.requireManageSync(user);
        Map<String, Object> m = new LinkedHashMap<>();
        long t0 = System.currentTimeMillis();
        boolean isOAuth = props.auth().type() == AuthType.OAUTH2_CLIENT_CREDENTIALS;
        if (isOAuth) {
            try {
                var tc = auth.verifyToken();
                m.put("tokenOk", true);
                m.put("tokenLatencyMs", tc.latencyMs());
                m.put("tokenExpiresIn", tc.expiresInSeconds());
            } catch (FaAuthException e) {
                m.put("ok", false);
                m.put("tokenOk", false);
                m.put("status", e.getStatus());
                m.put("message", e.getMessage());
                m.put("latencyMs", System.currentTimeMillis() - t0);
                return ApiResponse.success(m);
            } catch (Exception e) {
                m.put("ok", false);
                m.put("tokenOk", false);
                m.put("status", 0);
                m.put("message", "Lỗi kết nối tới Token URL: " + FaSyncService.rootMessage(e));
                m.put("latencyMs", System.currentTimeMillis() - t0);
                return ApiResponse.success(m);
            }
        }
        try {
            com.fasterxml.jackson.databind.JsonNode resp;
            try {
                resp = client.getTechSpecs(new TechSpecQuery(null, null, null, null, 1, 0));
            } catch (FaUpstreamException first400) {
                if (first400.getStatus() != 400) throw first400;
                // Một số API bắt buộc có bộ lọc ngày -> thử lại đúng khoảng đồng bộ 48h
                java.time.Instant now = java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
                resp = client.getTechSpecs(new TechSpecQuery(null, null,
                        now.minus(48, java.time.temporal.ChronoUnit.HOURS).toString(), now.toString(), 1, 0));
            }
            int total = resp == null ? -1 : resp.path("totalCount").asInt(-1);
            m.put("ok", true);
            m.put("status", 200);
            m.put("totalCount", total);
            m.put("message", (isOAuth ? "Token OK · " : "") + "API 200 OK" + (total >= 0 ? " (" + total + " PO)" : ""));
        } catch (FaUpstreamException e) {
            m.put("ok", false);
            m.put("status", e.getStatus());
            String prefix = isOAuth ? "Token OK nhưng " : "";
            String hint = switch (e.getStatus()) {
                case 401 -> "API từ chối token (401 — kiểm tra scope/audience hoặc header phụ)";
                case 403 -> "API trả 403 Forbidden (quyền API của Trax có thể chưa được adidas duyệt)";
                case 404 -> "API trả 404 Not Found (kiểm tra lại Base URL)";
                default -> "API trả lỗi " + e.getStatus();
            };
            m.put("message", prefix + hint);
        } catch (Exception e) {
            m.put("ok", false);
            m.put("status", 0);
            m.put("message", (isOAuth ? "Token OK nhưng không gọi được Base URL: " : "") + FaSyncService.rootMessage(e));
        }
        m.put("latencyMs", System.currentTimeMillis() - t0);
        return ApiResponse.success(m);
    }

    /** Xoá dữ liệu lấy từ MOCK (dùng 1 lần khi chuyển sang API thật). */
    @DeleteMapping("/mock-data")
    public ApiResponse<Map<String, Object>> purgeMock(@CurrentUser UserDetailsImpl user) {
        access.requireManageSync(user);
        if (sync.isRunning()) throw new FaSyncService.FaSyncBusyException();
        int n = specRepo.purgeMockData();
        return ApiResponse.success("Đã xoá " + n + " PO dữ liệu mock", Map.of("deleted", n));
    }
}
