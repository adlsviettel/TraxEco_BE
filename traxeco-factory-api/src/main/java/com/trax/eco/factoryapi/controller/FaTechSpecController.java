package com.trax.eco.factoryapi.controller;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository.PageResult;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository.SpecFilter;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository.StyleFilter;
import com.trax.eco.factoryapi.security.FaAccess;
import com.trax.eco.factoryapi.service.FaSyncService;
import com.trax.eco.payload.response.ApiResponse;
import com.trax.eco.security.annotation.CurrentUser;
import com.trax.eco.security.services.UserDetailsImpl;

/** Đọc dữ liệu đã đồng bộ (DB) — theo Style và theo PO. Mọi endpoint đều kiểm tra quyền xem trang. */
@RestController
@RequestMapping("/api/factory-api")
public class FaTechSpecController {

    /** Giới hạn số PO mỗi lần xuất Excel (tránh tràn bộ nhớ service 384MB). */
    static final int EXPORT_MAX_ROWS = 3000;

    private final FaTechSpecRepository repo;
    private final FaSyncService sync;
    private final ObjectMapper mapper;
    private final FaAccess access;

    public FaTechSpecController(FaTechSpecRepository repo, FaSyncService sync, ObjectMapper mapper, FaAccess access) {
        this.repo = repo;
        this.sync = sync;
        this.mapper = mapper;
        this.access = access;
    }

    @GetMapping("/styles")
    public ApiResponse<Map<String, Object>> styles(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size,
            @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_STYLES);
        int s = clamp(size, 1, 200);
        PageResult r = repo.listStyles(new StyleFilter(q, date(from), date(to)), Math.max(0, page), s);
        return ApiResponse.success(page(r, page, s));
    }

    @GetMapping("/specs")
    public ApiResponse<Map<String, Object>> specs(
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String recipe,
            @RequestParam(required = false) String article,
            @RequestParam(required = false) String working,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String orderType,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SPECS);
        int s = clamp(size, 1, 500);
        SpecFilter f = new SpecFilter(split(po), split(recipe), article, working, q, date(from), date(to), orderType);
        PageResult r = repo.listSpecs(f, Math.max(0, page), s);
        return ApiResponse.success(page(r, page, s));
    }

    /**
     * Dữ liệu xuất Excel theo đúng bộ lọc đang xem: thông tin PO + bảng Size / Roster (tối đa 3000 PO).
     * Chỉ trả về lineItems (không trả ảnh / parts / JSON gốc) để gói dữ liệu nhỏ gọn.
     */
    @GetMapping("/specs/export")
    public ApiResponse<Map<String, Object>> export(
            @RequestParam(required = false) String po,
            @RequestParam(required = false) String recipe,
            @RequestParam(required = false) String article,
            @RequestParam(required = false) String working,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String from,
            @RequestParam(required = false) String to,
            @RequestParam(required = false) String orderType,
            @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SPECS);
        access.requireExport(user);
        SpecFilter f = new SpecFilter(split(po), split(recipe), article, working, q, date(from), date(to), orderType);
        long total = repo.countSpecs(f);
        List<Map<String, Object>> items = new ArrayList<>();
        repo.forEachSpecForExport(f, EXPORT_MAX_ROWS, (row, normalizedJson) -> {
            JsonNode norm = readTree(normalizedJson);
            JsonNode li = norm == null ? null : norm.get("lineItems");
            row.put("lineItems", li != null && li.isArray() ? li : mapper.createArrayNode());
            items.add(row);
        });
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", total);
        m.put("exported", items.size());
        m.put("truncated", total > items.size());
        m.put("items", items);
        return ApiResponse.success(m);
    }

    @GetMapping("/specs/{po}")
    public ResponseEntity<ApiResponse<Object>> detail(@PathVariable String po, @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SPECS);
        return repo.findDetail(po).<ResponseEntity<ApiResponse<Object>>>map(m -> {
            ObjectNode out = mapper.createObjectNode();
            JsonNode norm = readTree((String) m.remove("normalizedJson"));
            if (norm != null && norm.isObject()) out.setAll((ObjectNode) norm);
            out.set("raw", readTree((String) m.remove("rawJson")));
            ObjectNode meta = mapper.valueToTree(m);
            out.set("meta", meta);
            return ResponseEntity.ok(ApiResponse.success(out));
        }).orElseGet(() -> ResponseEntity.status(404).body(ApiResponse.error(404, "Không có PO " + po + " trong dữ liệu đã đồng bộ")));
    }

    @GetMapping("/specs/{po}/history")
    public ApiResponse<List<Map<String, Object>>> history(@PathVariable String po, @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SPECS);
        return ApiResponse.success(repo.history(po));
    }

    @GetMapping("/specs/{po}/history/{id}")
    public ResponseEntity<ApiResponse<Object>> historyItem(@PathVariable String po, @PathVariable long id,
            @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SPECS);
        return repo.historyRaw(po, id)
                .<ResponseEntity<ApiResponse<Object>>>map(raw -> ResponseEntity.ok(ApiResponse.success(readTree(raw))))
                .orElseGet(() -> ResponseEntity.status(404).body(ApiResponse.error(404, "Không tìm thấy bản lịch sử")));
    }

    /** Lấy lại PO này từ adidas ngay lập tức. */
    @PostMapping("/specs/{po}/refresh")
    public ApiResponse<Map<String, Object>> refresh(@PathVariable String po, @CurrentUser UserDetailsImpl user) {
        access.requireView(user, FaAccess.PAGE_SPECS);
        return ApiResponse.success(sync.refreshOne(po.trim()));
    }

    @GetMapping("/summary")
    public ApiResponse<Map<String, Object>> summary(@CurrentUser UserDetailsImpl user) {
        access.requireViewAny(user, FaAccess.ALL_PAGES);
        return ApiResponse.success(repo.summary());
    }

    // ----------------------------------------------------------------------

    private JsonNode readTree(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return mapper.readTree(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, Object> page(PageResult r, int page, int size) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", r.total());
        m.put("page", page);
        m.put("size", size);
        m.put("items", r.items());
        return m;
    }

    static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (!StringUtils.hasText(s)) return out;
        Arrays.stream(s.split("[,;\\s]+")).map(String::trim).filter(x -> !x.isEmpty()).limit(500).forEach(out::add);
        return out;
    }

    static LocalDate date(String s) {
        return StringUtils.hasText(s) ? LocalDate.parse(s.trim().substring(0, Math.min(10, s.trim().length()))) : null;
    }

    static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}
