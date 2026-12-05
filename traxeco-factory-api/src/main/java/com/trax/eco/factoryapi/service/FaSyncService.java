package com.trax.eco.factoryapi.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.ResourceAccessException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.trax.eco.factoryapi.client.FaAuthException;
import com.trax.eco.factoryapi.client.FaUpstreamException;
import com.trax.eco.factoryapi.client.FactoryApiClient;
import com.trax.eco.factoryapi.client.FactoryApiClient.TechSpecQuery;
import com.trax.eco.factoryapi.config.FactoryApiProperties;
import com.trax.eco.factoryapi.model.TechSpecModels.TechSpecView;
import com.trax.eco.factoryapi.repository.FaSyncRepository;
import com.trax.eco.factoryapi.repository.FaSyncRepository.SyncConfig;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository;
import com.trax.eco.factoryapi.repository.FaTechSpecRepository.TechSpecRow;

import jakarta.annotation.PreDestroy;

/**
 * Kéo /tech-specs từ adidas về dbo.FA_TechSpec.
 *  - Hằng ngày: cửa sổ createdAtStart = now - WindowHours (mặc định 48h để không sót khi có ngày lỗi).
 *  - Upsert theo PoNumber; so sánh SHA-256 nội dung -> chỉ ghi khi thay đổi, bản cũ vào FA_TechSpecHistory.
 *  - Mỗi lúc chỉ 1 lần chạy.
 */
@Service
public class FaSyncService {

    private static final Logger log = LoggerFactory.getLogger(FaSyncService.class);
    private static final int MAX_PAGES = 5000;
    private static final int MAX_TRACE_ENTRIES = 50;
    private static final int MAX_RESPONSE_PREVIEW_CHARS = 4000;
    private static final int BACKFILL_CHUNK_DAYS = 30;

    public enum UpsertResult { INSERTED, UPDATED, UNCHANGED }

    public record Window(String start, String end) {
    }

    public static class FaSyncBusyException extends RuntimeException {
        public FaSyncBusyException() {
            super("Đang có một lần đồng bộ chạy, vui lòng đợi xong.");
        }
    }

    private final FactoryApiClient client;
    private final TechSpecNormalizer normalizer;
    private final FaTechSpecRepository specs;
    private final FaSyncRepository syncRepo;
    private final FactoryApiProperties props;
    private final FaImageStorageService imageStorage;
    private final ObjectMapper mapper;
    private final TransactionTemplate tx;

    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile Long currentLogId;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "fa-sync-manual");
        t.setDaemon(true);
        return t;
    });

    public FaSyncService(FactoryApiClient client, TechSpecNormalizer normalizer, FaTechSpecRepository specs,
            FaSyncRepository syncRepo, FactoryApiProperties props, FaImageStorageService imageStorage,
            ObjectMapper mapper, PlatformTransactionManager txManager) {
        this.client = client;
        this.normalizer = normalizer;
        this.specs = specs;
        this.syncRepo = syncRepo;
        this.props = props;
        this.imageStorage = imageStorage;
        this.mapper = mapper;
        this.tx = new TransactionTemplate(txManager);
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public boolean isRunning() {
        return running.get();
    }

    public Long currentLogId() {
        return currentLogId;
    }

    // ------------------------------------------------------------- triggers

    /** Gọi từ scheduler theo mốc giờ cố định (quét đủ WindowHours, luôn giữ log). */
    public void runScheduled() {
        if (!running.compareAndSet(false, true)) {
            log.warn("[FactoryAPI] Scheduled sync skipped — another sync is running");
            return;
        }
        try {
            List<Window> windows = dailyWindows();
            long logId = startLog("SCHEDULED", "system", windows);
            execute(logId, "SCHEDULED", windows, false);
        } catch (Exception e) {
            log.error("[FactoryAPI] Scheduled sync crashed: {}", e.getMessage(), e);
        } finally {
            currentLogId = null;
            running.set(false);
        }
    }

    /**
     * Gọi từ scheduler định kỳ mỗi X phút (mặc định 1 giờ/lần):
     * quét cửa sổ nhẹ 12h gần nhất và lưu đầy đủ nhật ký + Request/Response Trace vào FA_SyncLog.
     */
    public void runInterval() {
        if (!running.compareAndSet(false, true)) {
            log.debug("[FactoryAPI] Interval sync skipped — another sync is running");
            return;
        }
        try {
            Instant now = Instant.now();
            List<Window> windows = List.of(new Window(iso(now.minus(12, ChronoUnit.HOURS)), iso(now)));
            long logId = startLog("INTERVAL", "system", windows);
            execute(logId, "INTERVAL", windows, false);
        } catch (Exception e) {
            log.error("[FactoryAPI] Interval sync crashed: {}", e.getMessage(), e);
        } finally {
            currentLogId = null;
            running.set(false);
        }
    }

    public long startManual(String user) {
        return launch("MANUAL", user, dailyWindows());
    }

    public long startBackfill(LocalDate from, LocalDate to, String user) {
        if (from == null || to == null || to.isBefore(from)) {
            throw new IllegalArgumentException("Khoảng ngày backfill không hợp lệ");
        }
        if (ChronoUnit.DAYS.between(from, to) > 3 * 366) {
            throw new IllegalArgumentException("Backfill tối đa 3 năm mỗi lần");
        }
        ZoneId zone = zone();
        List<Window> windows = new ArrayList<>();
        LocalDate cur = from;
        while (!cur.isAfter(to)) {
            LocalDate chunkEnd = cur.plusDays(BACKFILL_CHUNK_DAYS - 1L);
            if (chunkEnd.isAfter(to)) chunkEnd = to;
            windows.add(new Window(
                    iso(cur.atStartOfDay(zone).toInstant()),
                    iso(chunkEnd.plusDays(1).atStartOfDay(zone).toInstant().minusSeconds(1))));
            cur = chunkEnd.plusDays(1);
        }
        return launch("BACKFILL", user, windows);
    }

    private long launch(String type, String user, List<Window> windows) {
        if (!running.compareAndSet(false, true)) {
            throw new FaSyncBusyException();
        }
        try {
            long logId = startLog(type, user, windows);
            executor.submit(() -> {
                try {
                    execute(logId, type, windows, false);
                } finally {
                    currentLogId = null;
                    running.set(false);
                }
            });
            return logId;
        } catch (RuntimeException e) {
            currentLogId = null;
            running.set(false);
            throw e;
        }
    }

    private long startLog(String type, String user, List<Window> windows) {
        String ws = windows.isEmpty() ? null : windows.get(0).start();
        String we = windows.isEmpty() ? null : windows.get(windows.size() - 1).end();
        long id = syncRepo.startLog(type, user, ws, we, props.baseUrl());
        currentLogId = id;
        log.info("[FactoryAPI] Sync #{} started ({}, by {}, window {} -> {})", id, type, user, ws, we == null ? "now" : we);
        return id;
    }

    private List<Window> dailyWindows() {
        SyncConfig cfg = syncRepo.getConfig();
        int hours = Math.max(1, cfg.windowHours());
        Instant now = Instant.now();
        return List.of(new Window(iso(now.minus(hours, ChronoUnit.HOURS)), iso(now)));
    }

    // ------------------------------------------------------------- execution

    private void execute(long logId, String type, List<Window> windows, boolean omitIfNoChanges) {
        int[] c = new int[5]; // fetched, inserted, updated, unchanged, failed
        List<Map<String, Object>> reqTraces = new ArrayList<>();
        List<Map<String, Object>> resTraces = new ArrayList<>();
        String status;
        String message;
        int pageSize = Math.min(100, Math.max(1, safePageSize()));
        List<String> failedChunks = new ArrayList<>();
        try {
            for (Window w : windows) {
                try {
                    pullWindow(logId, w, pageSize, c, reqTraces, resTraces);
                } catch (FaUpstreamException chunkEx) {
                    // Khi chạy BACKFILL nhiều tháng mà 1 cụm ngày bị adidas lỗi 5xx (vd 503 External Dependency Failed)
                    // -> ghi nhận lỗi cụm đó và TIẾP TỤC các tháng còn lại thay vì dừng cả năm!
                    if (windows.size() > 1 && chunkEx.getStatus() >= 500) {
                        c[4]++;
                        String note = w.start().substring(0, Math.min(10, w.start().length())) + ".."
                                + w.end().substring(0, Math.min(10, w.end().length()))
                                + " (HTTP " + chunkEx.getStatus() + ")";
                        failedChunks.add(note);
                        appendErrorTrace(resTraces, reqTraces.size(), chunkEx.getStatus(),
                                "adidas trả lỗi " + chunkEx.getStatus() + " ở cụm " + note,
                                abbreviate(chunkEx.getBody(), MAX_RESPONSE_PREVIEW_CHARS));
                        log.warn("[FactoryAPI] Sync #{} chunk {} failed with HTTP {} — continuing next chunks",
                                logId, note, chunkEx.getStatus());
                        syncRepo.progress(logId, c[0], c[1], c[2], c[3], c[4]);
                    } else {
                        throw chunkEx;
                    }
                }
            }
            status = (c[4] > 0 || !failedChunks.isEmpty()) ? "PARTIAL" : "SUCCESS";
            message = String.format("Lấy %d: mới %d, cập nhật %d, không đổi %d, lỗi %d", c[0], c[1], c[2], c[3], c[4]);
            if (!failedChunks.isEmpty()) {
                message += " | Bỏ qua cụm lỗi adidas 5xx: " + String.join(", ", failedChunks);
            }
        } catch (FaAuthException e) {
            status = "FAILED";
            message = abbreviate(e.getMessage(), 600);
            appendErrorTrace(resTraces, reqTraces.size(), e.getStatus(), e.getMessage(), null);
        } catch (FaUpstreamException e) {
            status = "FAILED";
            message = "adidas trả lỗi " + e.getStatus() + upstreamHint(e.getStatus()) + " — " + abbreviate(e.getBody(), 400);
            appendErrorTrace(resTraces, reqTraces.size(), e.getStatus(), message, abbreviate(e.getBody(), MAX_RESPONSE_PREVIEW_CHARS));
        } catch (ResourceAccessException e) {
            status = "FAILED";
            message = "Không kết nối được tới Factory API (" + props.baseUrl() + "): " + rootMessage(e);
            appendErrorTrace(resTraces, reqTraces.size(), 0, message, null);
        } catch (Exception e) {
            status = "FAILED";
            message = rootMessage(e);
            appendErrorTrace(resTraces, reqTraces.size(), 0, message, null);
            log.error("[FactoryAPI] Sync #{} failed", logId, e);
        }
        if (omitIfNoChanges && "SUCCESS".equals(status) && c[1] == 0 && c[2] == 0 && c[4] == 0) {
            syncRepo.deleteLog(logId);
            log.info("[FactoryAPI] Interval sync #{} OK (0 new/updated out of {} fetched — omitted from SyncLog table)", logId, c[0]);
            return;
        }
        syncRepo.finishLog(logId, status, c[0], c[1], c[2], c[3], c[4], message,
                serializeTrace(reqTraces), serializeTrace(resTraces));
        log.info("[FactoryAPI] Sync #{} {}: {}", logId, status, message);
    }

    private void pullWindow(long logId, Window w, int pageSize, int[] c,
            List<Map<String, Object>> reqTraces, List<Map<String, Object>> resTraces) {
        int offset = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            TechSpecQuery query = new TechSpecQuery(null, null, w.start(), w.end(), pageSize, offset);
            int seq = reqTraces.size() + 1;
            boolean recordTrace = reqTraces.size() < MAX_TRACE_ENTRIES;
            if (recordTrace) {
                Map<String, Object> reqEntry = new LinkedHashMap<>();
                reqEntry.put("seq", seq);
                reqEntry.put("timestamp", iso(Instant.now()));
                reqEntry.put("method", "GET");
                reqEntry.put("url", client.buildTechSpecsUri(query).toString());
                reqEntry.put("headers", client.safeRequestHeaders());
                Map<String, Object> qp = new LinkedHashMap<>();
                qp.put("createdAtStart", w.start());
                qp.put("createdAtEnd", w.end());
                qp.put("limit", pageSize);
                qp.put("offset", offset);
                reqEntry.put("query", qp);
                reqTraces.add(reqEntry);
            }

            FactoryApiClient.TechSpecsResponse traced = fetchPageWithRetry(query, logId);
            JsonNode resp = traced.body();
            JsonNode arr = items(resp);
            int itemCount = arr == null ? 0 : arr.size();
            int total = resp == null ? -1 : resp.path("totalCount").asInt(-1);

            if (recordTrace) {
                Map<String, Object> resEntry = new LinkedHashMap<>();
                resEntry.put("seq", seq);
                resEntry.put("status", traced.status());
                resEntry.put("latencyMs", traced.latencyMs());
                if (total >= 0) resEntry.put("totalCount", total);
                resEntry.put("itemCount", itemCount);
                List<String> samplePos = new ArrayList<>();
                if (arr != null) {
                    for (int idx = 0; idx < Math.min(5, arr.size()); idx++) {
                        String po = TechSpecNormalizer.text(arr.get(idx), "poNumber");
                        if (po == null || po.isBlank()) po = TechSpecNormalizer.text(arr.get(idx), "techDocNumber");
                        if (po == null || po.isBlank()) po = "RECIPE-" + TechSpecNormalizer.text(arr.get(idx), "recipeId");
                        samplePos.add(po);
                    }
                }
                resEntry.put("samplePoNumbers", samplePos);
                resEntry.put("rawPreview", previewJson(resp));
                resTraces.add(resEntry);
            }

            if (arr == null || arr.size() == 0) break;
            for (JsonNode item : arr) {
                c[0]++;
                try {
                    switch (upsertOne(item, logId)) {
                        case INSERTED -> c[1]++;
                        case UPDATED -> c[2]++;
                        case UNCHANGED -> c[3]++;
                    }
                } catch (Exception e) {
                    c[4]++;
                    log.warn("[FactoryAPI] Sync #{} item failed: {}", logId, rootMessage(e));
                }
            }
            syncRepo.progress(logId, c[0], c[1], c[2], c[3], c[4]);
            offset += arr.size();
            if (total >= 0 && offset >= total) break;
            if (arr.size() < pageSize && total < 0) break;
        }
    }

    /** Thời gian chờ cơ sở giữa các lần thử lại (2s, 4s). Để package-private cho unit test rút ngắn. */
    long retryBaseDelayMs = 2000L;

    /** Tự động thử lại tối đa 2 lần (2s, 4s) khi adidas bị lỗi tạm thời 502/503/504. */
    FactoryApiClient.TechSpecsResponse fetchPageWithRetry(TechSpecQuery query, long logId) {
        int maxAttempts = 3;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return client.getTechSpecsTraced(query);
            } catch (FaUpstreamException ex) {
                boolean retryable = ex.getStatus() == 502 || ex.getStatus() == 503 || ex.getStatus() == 504;
                if (!retryable || attempt == maxAttempts) {
                    throw ex;
                }
                long waitMs = attempt * retryBaseDelayMs;
                log.warn("[FactoryAPI] Sync #{} HTTP {} (attempt {}/{}) — retrying in {}ms...",
                        logId, ex.getStatus(), attempt, maxAttempts, waitMs);
                try {
                    Thread.sleep(waitMs);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Unreachable");
    }

    private void appendErrorTrace(List<Map<String, Object>> resTraces, int seq, int status, String error, String rawBody) {
        if (resTraces.size() >= MAX_TRACE_ENTRIES) return;
        Map<String, Object> err = new LinkedHashMap<>();
        err.put("seq", Math.max(1, seq));
        err.put("status", status);
        err.put("error", error);
        if (rawBody != null && !rawBody.isBlank()) {
            err.put("rawBody", rawBody);
        }
        resTraces.add(err);
    }

    private String previewJson(JsonNode node) {
        if (node == null) return null;
        try {
            String raw = mapper.writeValueAsString(node);
            if (raw.length() <= MAX_RESPONSE_PREVIEW_CHARS) return raw;
            return raw.substring(0, MAX_RESPONSE_PREVIEW_CHARS) + "… (truncated, total " + raw.length() + " chars)";
        } catch (Exception e) {
            return null;
        }
    }

    private String serializeTrace(List<Map<String, Object>> entries) {
        if (entries == null || entries.isEmpty()) return null;
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(entries);
        } catch (Exception e) {
            return null;
        }
    }

    /** Làm mới 1 PO từ adidas (khi người dùng bấm "Làm mới" hoặc sau khi tải ZIP). */
    public Map<String, Object> refreshOne(String poNumber) {
        JsonNode resp = client.getTechSpecs(new TechSpecQuery(null, List.of(poNumber), null, null, 10, 0));
        JsonNode arr = items(resp);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("poNumber", poNumber);
        if (arr != null) {
            for (JsonNode item : arr) {
                if (poNumber.equals(TechSpecNormalizer.text(item, "poNumber"))) {
                    out.put("found", true);
                    out.put("result", upsertOne(item, null).name());
                    return out;
                }
            }
        }
        out.put("found", false);
        return out;
    }

    public void refreshOneQuietly(String poNumber) {
        CompletableFuture.runAsync(() -> {
            try {
                refreshOne(poNumber);
            } catch (Exception e) {
                log.debug("[FactoryAPI] background refresh {} failed: {}", poNumber, e.getMessage());
            }
        });
    }

    public UpsertResult upsertOne(JsonNode item, Long logId) {
        TechSpecView v = normalizer.normalize(item);
        String po = v.poNumber();
        if (po == null || po.isBlank()) {
            // Một số bản ghi trên adidas GTS chưa gán poNumber -> dùng techDocNumber / customerOrderNumber / recipeId làm khoá
            if (v.techDocNumber() != null && !v.techDocNumber().isBlank()) po = v.techDocNumber();
            else if (v.customerOrderNumber() != null && !v.customerOrderNumber().isBlank()) po = v.customerOrderNumber();
            else if (v.recipeId() != null && !v.recipeId().isBlank()) po = "RECIPE-" + v.recipeId();
            else throw new IllegalArgumentException("Bản ghi không có poNumber / techDocNumber / recipeId");
        }
        String raw = canonicalJson(item);
        String hash = sha256(raw);
        // Lưu ảnh mẫu từ CDN adidas về server nội bộ 192.168.1.248 (gom theo recipeId, chống tải trùng)
        Map<String, String> cachedImages = imageStorage.cacheImages(v.recipeId(), po, v.images());
        TechSpecView stored = v.withImages(cachedImages);
        String normalizedJson;
        try {
            ObjectNode n = mapper.valueToTree(stored);
            n.remove("raw");
            normalizedJson = mapper.writeValueAsString(n);
        } catch (Exception e) {
            throw new IllegalStateException("Không serialize được tech spec " + po, e);
        }
        String thumb = thumbnail(cachedImages);
        TechSpecRow row = new TechSpecRow(po.trim(), stored.recipeId(), stored.techDocNumber(), stored.customerOrderNumber(),
                stored.referencePONumber(), stored.articleNumber(), stored.workingNumber(), stored.customerPO(), stored.customerName(),
                stored.retailerName(), stored.destination(), stored.orderType(), stored.priorityType(), stored.leagueRule(), stored.factoryCode(),
                parseDate(stored.orderDate()), stored.techDocCreatedAt(), stored.totalQuantity(), thumb,
                stored.specWarnings() == null ? 0 : stored.specWarnings().size(), normalizedJson, raw, hash, props.baseUrl(), logId);

        return tx.execute(status -> {
            var existing = specs.findHash(row.poNumber());
            if (existing.isEmpty()) {
                specs.insert(row);
                return UpsertResult.INSERTED;
            }
            if (hash.equals(existing.get())) {
                // Nếu dữ liệu cũ vẫn đang trỏ link CDN ngoài mà ảnh đã tải về 192.168.1.248 -> cập nhật luôn sang link nội bộ
                if (imageStorage.isEnabled() && imageStorage.isLocalUrl(thumb)) {
                    String curThumb = specs.findThumbnail(row.poNumber());
                    if (!imageStorage.isLocalUrl(curThumb)) {
                        specs.updateCachedImages(row.poNumber(), thumb, normalizedJson, logId);
                        return UpsertResult.UNCHANGED;
                    }
                }
                specs.touch(row.poNumber(), logId);
                return UpsertResult.UNCHANGED;
            }
            specs.updateChanged(row);
            return UpsertResult.UPDATED;
        });
    }

    // --------------------------------------------------------------- helpers

    private int safePageSize() {
        try {
            return syncRepo.getConfig().pageSize();
        } catch (Exception e) {
            return 100;
        }
    }

    private ZoneId zone() {
        try {
            return ZoneId.of(props.sync().zone());
        } catch (Exception e) {
            return ZoneId.systemDefault();
        }
    }

    static JsonNode items(JsonNode root) {
        if (root == null) return null;
        JsonNode arr = root.path("_embedded").path("techSpecs");
        if (arr.isArray()) return arr;
        if (root.isArray()) return root;
        if (root.path("techSpecs").isArray()) return root.path("techSpecs");
        if (root.path("items").isArray()) return root.path("items");
        return null;
    }

    /** JSON chuẩn hoá thứ tự field (bỏ _links) để hash ổn định. */
    String canonicalJson(JsonNode item) {
        try {
            return mapper.writeValueAsString(sortFields(item, true));
        } catch (Exception e) {
            return item.toString();
        }
    }

    private JsonNode sortFields(JsonNode n, boolean root) {
        if (n.isObject()) {
            TreeMap<String, JsonNode> sorted = new TreeMap<>();
            Iterator<Map.Entry<String, JsonNode>> it = n.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                if (root && "_links".equals(e.getKey())) continue;
                sorted.put(e.getKey(), sortFields(e.getValue(), false));
            }
            ObjectNode o = mapper.createObjectNode();
            sorted.forEach(o::set);
            return o;
        }
        if (n.isArray()) {
            ArrayNode a = mapper.createArrayNode();
            for (JsonNode e : n) a.add(sortFields(e, false));
            return a;
        }
        return n;
    }

    static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    static String thumbnail(Map<String, String> images) {
        if (images == null || images.isEmpty()) return null;
        for (String k : List.of("Front", "Hero", "Back")) {
            if (images.get(k) != null) return images.get(k);
        }
        return images.values().iterator().next();
    }

    static LocalDate parseDate(String s) {
        if (s == null || s.length() < 10) return null;
        try {
            return LocalDate.parse(s.substring(0, 10));
        } catch (Exception e) {
            return null;
        }
    }

    static String iso(Instant i) {
        return i.truncatedTo(ChronoUnit.SECONDS).toString();
    }

    static String upstreamHint(int status) {
        return switch (status) {
            case 401 -> " (credentials sai/hết hạn — kiểm tra config/factory-api.properties)";
            case 403 -> " (không có quyền — có thể application ID của Trax chưa được adidas duyệt)";
            case 404 -> " (sai base URL / endpoint)";
            default -> "";
        };
    }

    static String abbreviate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    public static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) t = t.getCause();
        String msg = t.getMessage();
        return t.getClass().getSimpleName() + (msg != null ? ": " + msg : "");
    }
}
