package com.trax.eco.service;

import com.trax.eco.dto.request.qcfb.AddDefectRequest;
import com.trax.eco.exception.BadRequestException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Fabric Inspection (kiểm tra cây vải) — thay thế app Xamarin QCFW.
 *
 * Ghi dữ liệu TƯƠNG THÍCH 100% với SP legacy DtradeProduction.dbo.InlineFBGetData (app Xamarin vẫn đang chạy song song):
 *  - Header kiểm: InlineFBRollInspt (1 dòng / cuộn, khoá RollNameID = QrCode)
 *  - Chi tiết lỗi: InlineFBRollInsptDefct (gộp theo RollNameID + DefectCode + DefectPoint, đếm QtyDefect)
 *  - Kết quả: InsptReslt ('P'/'F') + InsptReltPer (điểm TB làm tròn, dạng chuỗi)
 *  - Ảnh: file .jpg trong thư mục FbwarehouseImg, DB chỉ lưu tên (không đuôi), nối bằng dấu phẩy.
 *
 * Khác biệt có chủ đích so với app cũ (sửa bug):
 *  - Kết quả được tính ở SERVER và cập nhật lại sau MỌI thay đổi lỗi / số đo (app cũ không cập nhật khi xoá lỗi).
 *  - Ưu tiên số đo thực tế (Yard / khổ đo) để tính điểm, fallback về số liệu Packing List nếu chưa nhập.
 *  - InsptWidthEx được tính từ giá trị MỚI (app cũ luôn chậm 1 nhịp).
 */
@Service
public class QCFBInspectionService {

    private static final Logger logger = LoggerFactory.getLogger(QCFBInspectionService.class);

    private static final DateTimeFormatter IMG_NAME_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss");
    private static final int PALLET_MAX_LEN = 10;
    private static final int IMG_REPORT_MAX_LEN = 255;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.trax.eco.scoring.QCFBScoringService scoringService;

    @Value("${app.qcfb.pass-threshold:15}")
    private double passThreshold;

    @Value("${app.qcfb.image-dir:\\\\192.168.1.248\\qc f1\\FbwarehouseImg}")
    private String imageDir;

    @Value("${app.qcfb.image-base-url:http://192.168.1.248/FbwarehouseImg}")
    private String imageBaseUrl;

    // ============================================================
    // FIELD MAPPING (UI field -> DB column)
    // ============================================================

    private enum FieldType { NUMBER, TEXT, FLAG, PALLET }

    private record FieldDef(String column, FieldType type, int maxLen, boolean affectsResult) {}

    private static final Map<String, FieldDef> FIELDS = new LinkedHashMap<>();

    static {
        FIELDS.put("wb", new FieldDef("InsptWidthB", FieldType.NUMBER, 0, true));
        FIELDS.put("wm", new FieldDef("InsptWidthM", FieldType.NUMBER, 0, true));
        FIELDS.put("we", new FieldDef("InsptWidthE", FieldType.NUMBER, 0, true));
        FIELDS.put("ya", new FieldDef("InsptLenght", FieldType.NUMBER, 0, true));
        FIELDS.put("ms", new FieldDef("Actual_Measured_Moisture", FieldType.NUMBER, 0, false));
        FIELDS.put("gsm", new FieldDef("GSM", FieldType.TEXT, 10, false));
        FIELDS.put("distance", new FieldDef("Distance_2stripes", FieldType.TEXT, 255, false));
        FIELDS.put("cyclestandard", new FieldDef("CycleStandard", FieldType.NUMBER, 0, false));
        FIELDS.put("cycleactual", new FieldDef("CycleActual", FieldType.NUMBER, 0, false));
        FIELDS.put("cycleac", new FieldDef("CycleActual", FieldType.NUMBER, 0, false));
        FIELDS.put("cyclenumber", new FieldDef("CycleNumber", FieldType.NUMBER, 0, false));
        FIELDS.put("cyclenum", new FieldDef("CycleNumber", FieldType.NUMBER, 0, false));
        FIELDS.put("cyclehori", new FieldDef("CicleHorizontal", FieldType.TEXT, 255, false));
        FIELDS.put("cyclever", new FieldDef("CicleVertical", FieldType.TEXT, 255, false));
        FIELDS.put("note", new FieldDef("Note", FieldType.TEXT, 4000, false));
        FIELDS.put("upnote", new FieldDef("Note", FieldType.TEXT, 4000, false));
        FIELDS.put("colorapp", new FieldDef("ColorApp", FieldType.FLAG, 0, false));
        FIELDS.put("color", new FieldDef("ColorApp", FieldType.FLAG, 0, false));
        FIELDS.put("handfeel", new FieldDef("Handfeel", FieldType.FLAG, 0, false));
        FIELDS.put("odortest", new FieldDef("OdorTest", FieldType.FLAG, 0, false));
        FIELDS.put("pallet", new FieldDef("RollGroup", FieldType.PALLET, PALLET_MAX_LEN, false));
        FIELDS.put("uppallet", new FieldDef("RollGroup", FieldType.PALLET, PALLET_MAX_LEN, false));
    }

    // ============================================================
    // ROLL LIFECYCLE
    // ============================================================

    public Map<String, Object> checkRoll(String qrCode) {
        String qr = requireQr(qrCode);
        Map<String, Object> result = new LinkedHashMap<>();
        Integer pk = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM InlineFBWHPkList WITH(NOLOCK) WHERE QrCode = ?", Integer.class, qr);
        boolean exists = pk != null && pk > 0;
        result.put("exists", exists);
        if (!exists) {
            result.put("isInspected", false);
            result.put("isCompleted", false);
            return result;
        }
        List<Map<String, Object>> inspt = jdbcTemplate.queryForList(
                "SELECT TOP 1 Status FROM InlineFBRollInspt WITH(NOLOCK) WHERE RollNameID = ?", qr);
        result.put("isInspected", !inspt.isEmpty());
        result.put("isCompleted", !inspt.isEmpty() && "COMPLETED".equalsIgnoreCase(str(inspt.get(0).get("Status"))));
        return result;
    }

    /**
     * Tạo header kiểm (idempotent) — giống SP mode 3:
     * InsptWeight = NW, Standard_Moisture = độ ẩm chuẩn, ColorApp = Handfeel = 1, InsptReslt = 'P', InsptReltPer = '0'.
     */
    @Transactional
    public Map<String, Object> initRoll(String qrCode, String username, String factory, String customer) {
        String qr = requireQr(qrCode);
        Map<String, Object> rollInfo = loadRollInfo(qr);
        if (rollInfo == null) {
            throw new BadRequestException("Không tìm thấy cuộn vải trong Packing List: " + qr);
        }

        // Giống SP mode 0/1: nếu cuộn chưa có trong kho (InlineFBRollDataDtl) thì nhập kho tự động
        ensureWarehouseRecord(qr, username, factory);

        jdbcTemplate.update(
                "INSERT INTO InlineFBRollInspt (RollNameID, InsptDate, InsptWeight, CreatedBy, Fac, ColorApp, Handfeel, InsptReslt, InsptReltPer, Standard_Moisture) " +
                "SELECT ?, GETDATE(), ?, ?, ?, 1, 1, 'P', '0', ? " +
                "WHERE NOT EXISTS (SELECT 1 FROM InlineFBRollInspt WITH (UPDLOCK, HOLDLOCK) WHERE RollNameID = ?)",
                qr, toDouble(rollInfo.get("NW")), truncate(username, 20), truncate(factory, 5),
                toDouble(rollInfo.get("ItemMoisture")), qr);

        return buildState(qr, customer);
    }

    /** Kiểm lại: xoá dữ liệu kiểm cũ (giống SP mode 4) rồi tạo header mới. */
    @Transactional
    public Map<String, Object> reinspect(String qrCode, String username, String factory, String customer) {
        String qr = requireQr(qrCode);
        jdbcTemplate.update("DELETE FROM InlineFBRollInsptDefct WHERE RollNameID = ?", qr);
        jdbcTemplate.update("DELETE FROM InlineFBRollInspt WHERE RollNameID = ?", qr);
        logger.info("[QCFB] Re-inspect roll {} by {} ({})", qr, username, factory);
        return initRoll(qr, username, factory, customer);
    }

    public Map<String, Object> getRollState(String qrCode, String customer) {
        String qr = requireQr(qrCode);
        return buildState(qr, customer);
    }

    @Transactional
    public Map<String, Object> completeInspection(String qrCode, String customer) {
        String qr = requireInspected(qrCode);
        Map<String, Object> state = recalculate(qr, customer);
        jdbcTemplate.update("UPDATE InlineFBRollInspt SET Status = 'COMPLETED', RecoredDate = GETDATE() WHERE RollNameID = ?", qr);
        @SuppressWarnings("unchecked")
        Map<String, Object> insp = (Map<String, Object>) state.get("inspectionData");
        if (insp != null) insp.put("status", "COMPLETED");
        return state;
    }

    // ============================================================
    // MEASUREMENTS
    // ============================================================

    @Transactional
    public Map<String, Object> updateField(String qrCode, String field, String rawValue,
                                           String username, String factory, String customer) {
        String qr = requireInspected(qrCode);
        if (field == null) throw new BadRequestException("Thiếu tên field");
        FieldDef def = FIELDS.get(field.trim().toLowerCase(Locale.ROOT));
        if (def == null) {
            throw new BadRequestException("Field không hợp lệ: " + field);
        }
        String value = rawValue == null ? null : rawValue.trim();
        boolean empty = value == null || value.isEmpty();

        switch (def.type()) {
            case NUMBER -> {
                Double num = empty ? null : parseNumber(value, field);
                if (num != null && num < 0) throw new BadRequestException("Giá trị không được âm: " + field);
                jdbcTemplate.update("UPDATE InlineFBRollInspt SET " + def.column() + " = ?, RecoredDate = GETDATE() WHERE RollNameID = ?", num, qr);
                if (def.column().startsWith("InsptWidth")) {
                    // Tính lại khổ trung bình từ giá trị MỚI (trung bình các khổ đã nhập)
                    String n = "(CASE WHEN InsptWidthB > 0 THEN 1 ELSE 0 END + CASE WHEN InsptWidthM > 0 THEN 1 ELSE 0 END + CASE WHEN InsptWidthE > 0 THEN 1 ELSE 0 END)";
                    jdbcTemplate.update(
                            "UPDATE InlineFBRollInspt SET InsptWidthEx = CASE WHEN " + n + " = 0 THEN NULL " +
                            "ELSE ROUND((ISNULL(InsptWidthB,0) + ISNULL(InsptWidthM,0) + ISNULL(InsptWidthE,0)) / " + n + ", 0) END " +
                            "WHERE RollNameID = ?", qr);
                }
            }
            case TEXT -> {
                if (!empty && value.length() > def.maxLen()) {
                    throw new BadRequestException("Giá trị quá dài (tối đa " + def.maxLen() + " ký tự): " + field);
                }
                jdbcTemplate.update("UPDATE InlineFBRollInspt SET " + def.column() + " = ?, RecoredDate = GETDATE() WHERE RollNameID = ?",
                        empty ? null : value, qr);
            }
            case FLAG -> {
                Integer flag = null;
                if (!empty) {
                    if ("1".equals(value) || "P".equalsIgnoreCase(value) || "OK".equalsIgnoreCase(value)) flag = 1;
                    else if ("0".equals(value) || "F".equalsIgnoreCase(value) || "NG".equalsIgnoreCase(value)) flag = 0;
                    else throw new BadRequestException("Giá trị phải là 1 (OK) hoặc 0 (NG): " + field);
                }
                jdbcTemplate.update("UPDATE InlineFBRollInspt SET " + def.column() + " = ?, RecoredDate = GETDATE() WHERE RollNameID = ?", flag, qr);
            }
            case PALLET -> updatePallet(qr, empty ? null : value, username, factory);
        }

        return def.affectsResult() ? recalculate(qr, customer) : buildState(qr, customer);
    }

    /** Giống SP mode 5 'uppallet': RollGroup + vị trí kho + lịch sử vị trí (chỉ ghi lịch sử khi giá trị thay đổi). */
    private void updatePallet(String qr, String pallet, String username, String factory) {
        if (pallet == null) {
            jdbcTemplate.update("UPDATE InlineFBRollInspt SET RollGroup = NULL WHERE RollNameID = ?", qr);
            return;
        }
        String code = pallet.toUpperCase(Locale.ROOT);
        if (code.length() > PALLET_MAX_LEN) {
            throw new BadRequestException("Mã pallet tối đa " + PALLET_MAX_LEN + " ký tự");
        }
        String current = jdbcTemplate.query("SELECT RollGroup FROM InlineFBRollInspt WHERE RollNameID = ?",
                rs -> rs.next() ? rs.getString(1) : null, qr);
        jdbcTemplate.update("UPDATE InlineFBRollInspt SET RollGroup = ? WHERE RollNameID = ?", code, qr);
        jdbcTemplate.update("UPDATE InlineFBRollDataDtl SET RollLocation = ? WHERE RollNameID = ?", code, qr);
        if (!code.equalsIgnoreCase(str(current))) {
            jdbcTemplate.update("INSERT INTO InlineFBRollLocHis (RollNameID, PalletCode, RecoredDate, CreatedBy, Fac) VALUES (?, ?, GETDATE(), ?, ?)",
                    qr, code, truncate(username, 20), truncate(factory, 5));
        }
    }

    // ============================================================
    // DEFECTS
    // ============================================================

    /** Giống SP mode 6: cùng (mã lỗi + điểm) thì QtyDefect + 1, ảnh được nối vào PicLink. */
    @Transactional
    public Map<String, Object> addDefect(AddDefectRequest req, String username, String factory) {
        String qr = requireInspected(req.getQrCode());
        String code = req.getDefectCode().trim();
        int point = req.getPoint();
        if (point > 0) {
            com.trax.eco.scoring.QCFBScoringService.ActiveConfig cfg = scoringService.getConfigForCustomer(req.getCustomer());
            if (cfg.allowedPoints != null && !cfg.allowedPoints.isBlank()) {
                List<String> allowed = Arrays.stream(cfg.allowedPoints.split(",")).map(String::trim).toList();
                if (!allowed.contains(String.valueOf(point))) {
                    throw new BadRequestException("Điểm lỗi " + point + " không được phép cho khách hàng " + cfg.customer + " (Cho phép: " + cfg.allowedPoints + ")");
                }
            }
        }
        Integer master = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM InlineFBDefect WITH(NOLOCK) WHERE DefectCode = ?", Integer.class, code);
        if (master == null || master == 0) {
            throw new BadRequestException("Mã lỗi không tồn tại: " + code);
        }
        String img = cleanImgName(req.getImgName());
        String yard = req.getYard() == null ? "" : req.getYard().trim();

        List<Map<String, Object>> existing = jdbcTemplate.queryForList(
                "SELECT PicLink, YrdsDefect FROM InlineFBRollInsptDefct WITH (UPDLOCK, HOLDLOCK) " +
                "WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?", qr, code, point);

        if (existing.isEmpty()) {
            jdbcTemplate.update(
                    "INSERT INTO InlineFBRollInsptDefct (RollNameID, DefectCode, QtyDefect, DefectPoint, PicLink, RecoredDate, CreatedBy, Fac, YrdsDefect) " +
                    "VALUES (?, ?, 1, ?, ?, GETDATE(), ?, ?, ?)",
                    qr, code, point, img == null ? "" : img, truncate(username, 20), truncate(factory, 5), yard);
        } else {
            Map<String, Object> row = existing.get(0);
            String picLink = appendCsv(str(row.get("PicLink")), img);
            String yards = yard.isEmpty() ? str(row.get("YrdsDefect")) : appendCsv(str(row.get("YrdsDefect")), yard);
            jdbcTemplate.update(
                    "UPDATE InlineFBRollInsptDefct SET QtyDefect = ISNULL(QtyDefect, 0) + 1, PicLink = ?, YrdsDefect = ? " +
                    "WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                    picLink, yards, qr, code, point);
        }
        return recalculate(qr, req.getCustomer());
    }

    @Transactional
    public Map<String, Object> changeDefectQty(String qrCode, String defectCode, Integer point, Integer newQty, String customer) {
        String qr = requireInspected(qrCode);
        if (newQty == null) throw new BadRequestException("Thiếu số lượng mới (newQty)");
        int updated;
        if (newQty <= 0) {
            updated = jdbcTemplate.update("DELETE FROM InlineFBRollInsptDefct WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                    qr, defectCode, point);
        } else {
            updated = jdbcTemplate.update("UPDATE InlineFBRollInsptDefct SET QtyDefect = ? WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                    newQty, qr, defectCode, point);
        }
        if (updated == 0) throw new BadRequestException("Không tìm thấy dòng lỗi " + defectCode + " (" + point + " điểm)");
        return recalculate(qr, customer);
    }

    @Transactional
    public Map<String, Object> deleteDefect(String qrCode, String defectCode, Integer point, String customer) {
        String qr = requireInspected(qrCode);
        jdbcTemplate.update("DELETE FROM InlineFBRollInsptDefct WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?", qr, defectCode, point);
        return recalculate(qr, customer);
    }

    @Transactional
    public Map<String, Object> clearAllDefects(String qrCode, String customer) {
        String qr = requireInspected(qrCode);
        jdbcTemplate.update("DELETE FROM InlineFBRollInsptDefct WHERE RollNameID = ?", qr);
        return recalculate(qr, customer);
    }

    @Transactional
    public Map<String, Object> attachDefectImage(String qrCode, String defectCode, Integer point, String imgName, String customer) {
        String qr = requireInspected(qrCode);
        String img = cleanImgName(imgName);
        if (img == null) throw new BadRequestException("Tên ảnh không hợp lệ");
        String current = jdbcTemplate.query(
                "SELECT PicLink FROM InlineFBRollInsptDefct WITH (UPDLOCK) WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                rs -> rs.next() ? rs.getString(1) : null, qr, defectCode, point);
        int updated = jdbcTemplate.update(
                "UPDATE InlineFBRollInsptDefct SET PicLink = ? WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                appendCsv(str(current), img), qr, defectCode, point);
        if (updated == 0) throw new BadRequestException("Không tìm thấy dòng lỗi " + defectCode + " (" + point + " điểm)");
        return buildState(qr, customer);
    }

    /** Giống SP mode 5 'upimgreport'. Cột ImgRp chỉ dài 255 ký tự. */
    @Transactional
    public Map<String, Object> attachReportImage(String qrCode, String imgName, String customer) {
        String qr = requireInspected(qrCode);
        String img = cleanImgName(imgName);
        if (img == null) throw new BadRequestException("Tên ảnh không hợp lệ");
        String current = jdbcTemplate.query("SELECT ImgRp FROM InlineFBRollInspt WITH (UPDLOCK) WHERE RollNameID = ?",
                rs -> rs.next() ? rs.getString(1) : null, qr);
        String next = appendCsv(str(current), img);
        if (next.length() > IMG_REPORT_MAX_LEN) {
            throw new BadRequestException("Đã đạt giới hạn số ảnh báo cáo cho cuộn này");
        }
        jdbcTemplate.update("UPDATE InlineFBRollInspt SET ImgRp = ? WHERE RollNameID = ?", next, qr);
        return buildState(qr, customer);
    }

    @Transactional
    public Map<String, Object> deleteDefectImage(String qrCode, String defectCode, Integer point, String imgName, String customer) {
        String qr = requireInspected(qrCode);
        String img = cleanImgName(imgName);
        if (img == null) throw new BadRequestException("Tên ảnh không hợp lệ");
        String current = jdbcTemplate.query(
                "SELECT PicLink FROM InlineFBRollInsptDefct WITH (UPDLOCK) WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                rs -> rs.next() ? rs.getString(1) : null, qr, defectCode, point);
        String updatedCsv = removeCsv(str(current), img);
        int updated = jdbcTemplate.update(
                "UPDATE InlineFBRollInsptDefct SET PicLink = ? WHERE RollNameID = ? AND DefectCode = ? AND DefectPoint = ?",
                updatedCsv, qr, defectCode, point);
        if (updated == 0) throw new BadRequestException("Không tìm thấy dòng lỗi " + defectCode + " (" + point + " điểm)");
        return buildState(qr, customer);
    }

    @Transactional
    public Map<String, Object> deleteReportImage(String qrCode, String imgName, String customer) {
        String qr = requireInspected(qrCode);
        String img = cleanImgName(imgName);
        if (img == null) throw new BadRequestException("Tên ảnh không hợp lệ");
        String current = jdbcTemplate.query("SELECT ImgRp FROM InlineFBRollInspt WITH (UPDLOCK) WHERE RollNameID = ?",
                rs -> rs.next() ? rs.getString(1) : null, qr);
        String updatedCsv = removeCsv(str(current), img);
        jdbcTemplate.update("UPDATE InlineFBRollInspt SET ImgRp = ? WHERE RollNameID = ?", updatedCsv, qr);
        return buildState(qr, customer);
    }

    // ============================================================
    // MASTER DATA
    // ============================================================

    public List<Map<String, Object>> getDefectMasters() {
        return jdbcTemplate.queryForList(
                "SELECT DefectCode, DefectName, Desc1 AS DefectNameEn FROM InlineFBDefect WITH(NOLOCK) ORDER BY DefectCode");
    }

    public List<String> getCustomers() {
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT LTRIM(RTRIM(Customer)) AS Customer FROM InlineFBCustScoreCfg WITH(NOLOCK) " +
                "WHERE IsActive = 1 AND Customer <> 'DEFAULT' " +
                "UNION " +
                "SELECT DISTINCT LTRIM(RTRIM(CustmName)) AS Customer FROM InlineFGsWHCTNCustmMgnt WITH(NOLOCK) " +
                "WHERE ISNULL(LTRIM(RTRIM(CustmName)), '') <> '' " +
                "ORDER BY Customer", String.class);
    }

    /** Giống SP mode 9: các ghi chú đã dùng của nhà máy (hoặc tất cả nhà máy nếu là Admin/SuperAdmin). */
    public List<String> getNotes(String factory) {
        if (factory == null || factory.isBlank() || "ALL".equalsIgnoreCase(factory.trim())) {
            return jdbcTemplate.queryForList(
                    "SELECT DISTINCT TOP 300 CAST(LTRIM(RTRIM(Note)) AS NVARCHAR(500)) AS Note FROM InlineFBRollInspt WITH(NOLOCK) " +
                    "WHERE Note IS NOT NULL AND LTRIM(RTRIM(CAST(Note AS NVARCHAR(500)))) <> '' ORDER BY Note",
                    String.class);
        }
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT TOP 300 CAST(LTRIM(RTRIM(Note)) AS NVARCHAR(500)) AS Note FROM InlineFBRollInspt WITH(NOLOCK) " +
                "WHERE Fac = ? AND Note IS NOT NULL AND LTRIM(RTRIM(CAST(Note AS NVARCHAR(500)))) <> '' ORDER BY Note",
                String.class, factory.trim());
    }

    /** Các mã pallet đã dùng gần đây của nhà máy (master vị trí legacy - SP mode 11 - đang lỗi trên DB). */
    public List<Map<String, Object>> getLocations(String factory) {
        List<String> codes = (factory == null || factory.isBlank())
                ? jdbcTemplate.queryForList(
                        "SELECT DISTINCT TOP 500 PalletCode FROM InlineFBRollLocHis WITH(NOLOCK) " +
                        "WHERE RecoredDate >= DATEADD(DAY, -180, GETDATE()) AND ISNULL(PalletCode, '') <> '' ORDER BY PalletCode", String.class)
                : jdbcTemplate.queryForList(
                        "SELECT DISTINCT TOP 500 PalletCode FROM InlineFBRollLocHis WITH(NOLOCK) " +
                        "WHERE Fac = ? AND RecoredDate >= DATEADD(DAY, -180, GETDATE()) AND ISNULL(PalletCode, '') <> '' ORDER BY PalletCode",
                        String.class, factory);
        List<Map<String, Object>> result = new ArrayList<>();
        for (String c : codes) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", c.trim());
            m.put("shelf", null);
            m.put("level", null);
            m.put("seq", null);
            result.add(m);
        }
        return result;
    }

    // ============================================================
    // HISTORY & LOCATION (thay màn "List Inspection" / UpdateLocation)
    // ============================================================

    public List<Map<String, Object>> getHistory(String from, String to, boolean mine, boolean noPallet,
                                                String username, String factory, boolean isSuperAdmin) {
        return getHistory(from, to, mine, noPallet,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                username, factory, isSuperAdmin);
    }

    public List<Map<String, Object>> getHistory(String from, String to, boolean mine, boolean noPallet,
                                                String po, String invoice, String item, String color,
                                                String batchNo, String rollNo, String qrCode,
                                                String result, String pallet, String location,
                                                String inspector, String status, String supplier,
                                                String username, String factory, boolean isSuperAdmin) {
        StringBuilder sql = new StringBuilder(
                "SELECT TOP 3000 a.RollNameID AS QrCode, CONVERT(VARCHAR(16), a.InsptDate, 120) AS InsptDate, " +
                "b.InvoiceNo, b.OrderNumber, b.SupCode, b.RollItem AS Item, b.Color, b.BatchNo, b.RollNo, b.ShipLength, b.Width, " +
                "a.InsptLenght, a.InsptReslt AS Result, ISNULL(a.InsptReltPer, '0') AS AvgPoint, a.RollGroup AS Pallet, " +
                "d.RollLocation AS Location, a.Status, a.CreatedBy, a.Fac AS Fac " +
                "FROM InlineFBRollInspt a WITH(NOLOCK) " +
                "CROSS APPLY (SELECT TOP 1 * FROM InlineFBWHPkList p WITH(NOLOCK) WHERE p.QrCode = a.RollNameID ORDER BY p.RecNo DESC) b " +
                "OUTER APPLY (SELECT TOP 1 RollLocation FROM InlineFBRollDataDtl r WITH(NOLOCK) WHERE r.RollNameID = a.RollNameID) d " +
                "WHERE 1=1 ");
        List<Object> params = new ArrayList<>();

        boolean hasSpecificCriteria = (po != null && !po.isBlank()) ||
                (invoice != null && !invoice.isBlank()) ||
                (item != null && !item.isBlank()) ||
                (color != null && !color.isBlank()) ||
                (supplier != null && !supplier.isBlank()) ||
                (batchNo != null && !batchNo.isBlank()) ||
                (rollNo != null && !rollNo.isBlank()) ||
                (qrCode != null && !qrCode.isBlank()) ||
                (pallet != null && !pallet.isBlank());

        // Nếu KHÔNG có tiêu chí tìm kiếm đặc thù (như PO, Invoice, Item...) thì mới lọc theo khoảng ngày
        if (!hasSpecificCriteria && from != null && !from.isBlank()) {
            LocalDate fromDate = parseDate(from, LocalDate.now());
            LocalDate toDate = parseDate(to, fromDate);
            if (toDate.isBefore(fromDate)) {
                LocalDate tmp = fromDate; fromDate = toDate; toDate = tmp;
            }
            sql.append("AND a.InsptDate >= ? AND a.InsptDate < DATEADD(DAY, 1, ?) ");
            params.add(java.sql.Date.valueOf(fromDate));
            params.add(java.sql.Date.valueOf(toDate));
        }

        appendMultiLike(sql, params, "b.OrderNumber", po);
        appendMultiLike(sql, params, "b.InvoiceNo", invoice);
        appendMultiLike(sql, params, "b.RollItem", item);
        appendMultiLike(sql, params, "b.Color", color);
        appendMultiLike(sql, params, "b.SupCode", supplier);
        appendMultiLike(sql, params, "b.BatchNo", batchNo);
        appendMultiLike(sql, params, "b.RollNo", rollNo);
        appendMultiLike(sql, params, "a.RollNameID", qrCode);
        appendMultiLike(sql, params, "a.RollGroup", pallet);
        appendMultiLike(sql, params, "d.RollLocation", location);
        appendMultiLike(sql, params, "a.CreatedBy", inspector);

        if (result != null && !result.isBlank() && !"ALL".equalsIgnoreCase(result)) {
            sql.append("AND a.InsptReslt = ? ");
            params.add(result.trim().toUpperCase());
        }
        if (status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status)) {
            sql.append("AND a.Status = ? ");
            params.add(status.trim().toUpperCase());
        }

        if (mine && !hasSpecificCriteria) {
            sql.append("AND a.CreatedBy = ? ");
            params.add(username);
        } else if (factory != null && !factory.isBlank() && !"ALL".equalsIgnoreCase(factory.trim())) {
            sql.append("AND a.Fac = ? ");
            params.add(factory.trim());
        }

        if (noPallet) {
            sql.append("AND ISNULL(a.RollGroup, '') = '' ");
        }

        sql.append("ORDER BY a.InsptDate DESC");
        return jdbcTemplate.queryForList(sql.toString(), params.toArray());
    }

    private void appendMultiLike(StringBuilder sql, List<Object> params, String column, String rawValue) {
        if (rawValue == null || rawValue.isBlank()) return;
        String[] parts = rawValue.split("[,;\\r\\n]+");
        List<String> valid = Arrays.stream(parts).map(String::trim).filter(s -> !s.isEmpty()).toList();
        if (valid.isEmpty()) return;
        if (valid.size() == 1) {
            sql.append("AND ").append(column).append(" LIKE ? ");
            params.add("%" + valid.get(0) + "%");
        } else {
            sql.append("AND (");
            for (int i = 0; i < valid.size(); i++) {
                if (i > 0) sql.append(" OR ");
                sql.append(column).append(" LIKE ?");
                params.add("%" + valid.get(i) + "%");
            }
            sql.append(") ");
        }
    }

    public List<Map<String, Object>> getHistoryDefects(String qrCode) {
        return loadDefects(requireQr(qrCode));
    }

    /** Cập nhật vị trí/pallet cho nhiều cuộn (làm ĐÚNG chức năng 'updatelocationqc' vốn bị hỏng ở app cũ). */
    @Transactional
    public Map<String, Object> updateLocations(List<String> qrCodes, String location, String username, String factory) {
        String code = location == null ? "" : location.trim().toUpperCase(Locale.ROOT);
        if (code.isEmpty()) throw new BadRequestException("Thiếu mã vị trí / pallet");
        if (code.length() > PALLET_MAX_LEN) throw new BadRequestException("Mã vị trí / pallet tối đa " + PALLET_MAX_LEN + " ký tự");
        List<String> list = qrCodes.stream().filter(s -> s != null && !s.isBlank()).map(String::trim).distinct().toList();
        if (list.isEmpty()) throw new BadRequestException("Chưa chọn cuộn vải nào");
        if (list.size() > 1000) throw new BadRequestException("Tối đa 1000 cuộn mỗi lần cập nhật");

        String user = truncate(username, 20);
        String fac = truncate(factory, 5);
        List<Object[]> args = list.stream().map(q -> new Object[]{code, q}).toList();
        jdbcTemplate.batchUpdate("UPDATE InlineFBRollInspt SET RollGroup = ? WHERE RollNameID = ?", args);
        jdbcTemplate.batchUpdate("UPDATE InlineFBRollDataDtl SET RollLocation = ? WHERE RollNameID = ?", args);
        jdbcTemplate.batchUpdate("INSERT INTO InlineFBRollLocHis (RollNameID, PalletCode, RecoredDate, CreatedBy, Fac) VALUES (?, ?, GETDATE(), ?, ?)",
                list.stream().map(q -> new Object[]{q, code, user, fac}).toList());
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("updated", list.size());
        return res;
    }

    // ============================================================
    // IMAGES
    // ============================================================

    public String getImageBaseUrl() {
        return imageBaseUrl.endsWith("/") ? imageBaseUrl.substring(0, imageBaseUrl.length() - 1) : imageBaseUrl;
    }

    /**
     * Lưu ảnh vào thư mục FbwarehouseImg (cùng nơi app Xamarin và Daily Report đang dùng).
     * Tên: yyyyMMdd_HHmmss_<user>_<fac> (giống app cũ). Trả về tên KHÔNG có đuôi .jpg.
     */
    public Map<String, Object> uploadImage(MultipartFile file, String username, String factory) {
        if (file == null || file.isEmpty()) throw new BadRequestException("Chưa chọn ảnh");
        if (file.getSize() > 15L * 1024 * 1024) throw new BadRequestException("Ảnh quá lớn (tối đa 15MB)");
        try {
            byte[] bytes = file.getBytes();
            byte[] jpeg;
            if (isJpeg(bytes)) {
                jpeg = bytes; // giữ nguyên (FE đã nén + xoay đúng chiều)
            } else {
                BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
                if (img == null) throw new BadRequestException("Định dạng ảnh không được hỗ trợ (chỉ JPG/PNG/BMP)");
                BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
                rgb.createGraphics().drawImage(img, 0, 0, java.awt.Color.WHITE, null);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(rgb, "jpg", out);
                jpeg = out.toByteArray();
            }

            Path dir = Paths.get(imageDir);
            String base = IMG_NAME_FMT.format(LocalDateTime.now()) + "_" + safeNamePart(username) + "_" + safeNamePart(factory);
            String name = base;
            int i = 1;
            while (Files.exists(dir.resolve(name + ".jpg"))) {
                name = base + "_" + (i++);
            }
            Path target = dir.resolve(name + ".jpg").normalize();
            if (!target.startsWith(dir.normalize())) throw new BadRequestException("Tên ảnh không hợp lệ");
            Files.write(target, jpeg);

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("fileName", name);
            res.put("url", getImageBaseUrl() + "/" + name + ".jpg");
            return res;
        } catch (IOException e) {
            logger.error("[QCFB] Upload image failed: {}", e.getMessage(), e);
            throw new BadRequestException("Không lưu được ảnh lên máy chủ ảnh: " + e.getMessage());
        }
    }

    // ============================================================
    // STATE + SCORING
    // ============================================================

    /** Tính điểm, GHI InsptReslt / InsptReltPer xuống DB và trả về RollState. */
    private Map<String, Object> recalculate(String qr, String customer) {
        Map<String, Object> state = buildState(qr, customer);
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) state.get("result");
        if (result != null) {
            double avg = (double) result.get("avgPoint");
            jdbcTemplate.update("UPDATE InlineFBRollInspt SET InsptReslt = ?, InsptReltPer = ? WHERE RollNameID = ?",
                    result.get("status"), String.valueOf(Math.round(avg)), qr);
        }
        return state;
    }

    private Map<String, Object> buildState(String qr, String customer) {
        Map<String, Object> state = new LinkedHashMap<>();
        Map<String, Object> rollInfo = loadRollInfo(qr);
        Map<String, Object> insp = loadInspection(qr);
        List<Map<String, Object>> defects = insp == null ? List.of() : loadDefects(qr);
        state.put("rollInfo", rollInfo);
        state.put("inspectionData", insp);
        state.put("defects", defects);
        state.put("result", insp == null ? null : computeResult(rollInfo, insp, defects, customer));
        return state;
    }

    private Map<String, Object> computeResult(Map<String, Object> rollInfo, Map<String, Object> insp,
                                              List<Map<String, Object>> defects, String customer) {
        com.trax.eco.scoring.EvaluationResult eval = scoringService.evaluateRoll(rollInfo, insp, defects, customer, false);

        int totalPoints = 0;
        if (defects != null) {
            for (Map<String, Object> d : defects) {
                totalPoints += toInt(d.get("QtyDefect")) * toInt(d.get("DefectPoint"));
            }
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("totalPoints", totalPoints);
        r.put("avgPoint", eval.score());
        r.put("status", eval.status());
        r.put("scoreExpr", eval.scoreExpr());
        r.put("passExpr", eval.passExpr());
        r.put("failReasons", eval.failReasons());
        r.put("allowedPoints", eval.allowedPoints());
        r.put("threshold", passThreshold); // legacy fallback reference
        r.put("formula", eval.scoreExpr());
        r.put("yard", eval.variables().get("Y"));
        r.put("yardSource", eval.variables().getOrDefault("Y_SOURCE",
                (toDouble(eval.variables().get("YP")) != null && toDouble(eval.variables().get("YP")) > 0) ? "PACKING" : "ACTUAL"));
        r.put("width", eval.variables().get("W"));
        r.put("widthSource", eval.variables().getOrDefault("W_SOURCE",
                (toDouble(eval.variables().get("WP")) != null && toDouble(eval.variables().get("WP")) > 0) ? "PACKING" : "ACTUAL"));
        r.put("customer", eval.customer());
        return r;
    }

    private Map<String, Object> loadRollInfo(String qr) {
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
                "SELECT TOP 1 a.QrCode, a.InvoiceNo, a.SupCode, a.OrderNumber, a.RollItem AS Item, a.Color, a.ColorCode, " +
                "a.BatchNo, a.RollNo, a.NW, a.GW, a.Width, a.ShipLength, " +
                "(SELECT TOP 1 m.ItemMoisture FROM InlineFBStandardMoisture m WITH(NOLOCK) " +
                "   WHERE ISNULL(m.ItemCode, '') <> '' AND CHARINDEX(m.ItemCode, a.RollItem) > 0) AS ItemMoisture, " +
                "(SELECT TOP 1 c.Productname FROM [InlineERPRealesedproducts_#] c WITH(NOLOCK) " +
                "   WHERE ISNULL(a.RollItem, '') <> '' AND CHARINDEX(a.RollItem, c.Itemnumber) > 0) AS ProductName, " +
                "(SELECT TOP 1 d.RollLocation FROM InlineFBRollDataDtl d WITH(NOLOCK) WHERE d.RollNameID = a.QrCode) AS RollLocation " +
                "FROM InlineFBWHPkList a WITH(NOLOCK) WHERE a.QrCode = ? ORDER BY a.RecNo DESC", qr);
        if (list.isEmpty()) return null;
        Map<String, Object> row = list.get(0);
        Map<String, Object> info = new LinkedHashMap<>();
        for (String k : List.of("QrCode", "InvoiceNo", "SupCode", "OrderNumber", "Item", "Color", "ColorCode",
                "BatchNo", "RollNo", "NW", "GW", "Width", "ShipLength", "ItemMoisture")) {
            info.put(k, row.get(k));
        }
        info.put("GsmStandard", parseGsm(str(row.get("ProductName"))));
        info.put("RollLocation", row.get("RollLocation"));
        return info;
    }

    private Map<String, Object> loadInspection(String qr) {
        List<Map<String, Object>> list = jdbcTemplate.queryForList(
                "SELECT TOP 1 InsptWidthB, InsptWidthM, InsptWidthE, InsptLenght, Actual_Measured_Moisture, GSM, Distance_2stripes, " +
                "CycleStandard, CycleActual, CycleNumber, CicleHorizontal, CicleVertical, CAST(Note AS NVARCHAR(4000)) AS Note, RollGroup, " +
                "ColorApp, Handfeel, OdorTest, ImgRp, Status, CONVERT(VARCHAR(19), InsptDate, 120) AS InsptDate, CreatedBy " +
                "FROM InlineFBRollInspt WITH(NOLOCK) WHERE RollNameID = ? ORDER BY RecNo DESC", qr);
        if (list.isEmpty()) return null;
        Map<String, Object> r = list.get(0);
        Map<String, Object> m = new LinkedHashMap<>();
        Double wb = toDouble(r.get("InsptWidthB")), wm = toDouble(r.get("InsptWidthM")), we = toDouble(r.get("InsptWidthE"));
        m.put("wb", wb);
        m.put("wm", wm);
        m.put("we", we);
        m.put("widthAvg", averagePositive(wb, wm, we));
        m.put("ya", toDouble(r.get("InsptLenght")));
        m.put("ms", toDouble(r.get("Actual_Measured_Moisture")));
        m.put("gsm", r.get("GSM"));
        m.put("distance", r.get("Distance_2stripes"));
        m.put("cycleStandard", toDouble(r.get("CycleStandard")));
        m.put("cycleActual", toDouble(r.get("CycleActual")));
        m.put("cycleNumber", toDouble(r.get("CycleNumber")));
        m.put("cycleHori", r.get("CicleHorizontal"));
        m.put("cycleVer", r.get("CicleVertical"));
        m.put("note", r.get("Note"));
        m.put("pallet", r.get("RollGroup"));
        m.put("colorApp", toIntOrNull(r.get("ColorApp")));
        m.put("handfeel", toIntOrNull(r.get("Handfeel")));
        m.put("odorTest", toIntOrNull(r.get("OdorTest")));
        m.put("imgReport", splitCsv(str(r.get("ImgRp"))));
        m.put("status", r.get("Status"));
        m.put("insptDate", r.get("InsptDate"));
        m.put("createdBy", r.get("CreatedBy"));
        return m;
    }

    private List<Map<String, Object>> loadDefects(String qr) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT a.DefectCode, b.DefectName, b.Desc1 AS DefectNameEn, a.DefectPoint, a.QtyDefect, a.PicLink, a.YrdsDefect " +
                "FROM InlineFBRollInsptDefct a WITH(NOLOCK) " +
                "OUTER APPLY (SELECT TOP 1 DefectName, Desc1 FROM InlineFBDefect d WITH(NOLOCK) WHERE d.DefectCode = a.DefectCode) b " +
                "WHERE a.RollNameID = ? ORDER BY a.RecNo", qr);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("DefectCode", r.get("DefectCode"));
            m.put("DefectName", r.get("DefectName") != null ? r.get("DefectName") : r.get("DefectCode"));
            m.put("DefectNameEn", r.get("DefectNameEn"));
            m.put("DefectPoint", toInt(r.get("DefectPoint")));
            m.put("QtyDefect", toInt(r.get("QtyDefect")));
            m.put("PicLink", splitCsv(str(r.get("PicLink"))));
            m.put("YrdsDefect", r.get("YrdsDefect"));
            out.add(m);
        }
        return out;
    }

    /** Giống SP mode 0/1: cuộn chưa có trong InlineFBRollDataDtl thì gọi thủ tục nhập kho của hệ thống cũ. */
    private void ensureWarehouseRecord(String qr, String username, String factory) {
        Integer cnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM InlineFBRollDataDtl WITH(NOLOCK) WHERE RollNameID = ?", Integer.class, qr);
        if (cnt != null && cnt > 0) return;
        try {
            jdbcTemplate.update("EXEC DtradeProduction.dbo.InlineFBGetData 1, ?, ?, ?, '', '', '', '', '', ''",
                    qr, truncate(username, 20), truncate(factory, 5));
        } catch (Exception e) {
            // Không chặn việc kiểm vải nếu thủ tục nhập kho legacy lỗi
            logger.warn("[QCFB] Auto warehouse receive failed for {}: {}", qr, e.getMessage());
        }
    }

    // ============================================================
    // HELPERS
    // ============================================================

    private String requireQr(String qrCode) {
        if (qrCode == null || qrCode.trim().isEmpty()) throw new BadRequestException("Thiếu mã QR cuộn vải");
        return qrCode.trim();
    }

    private String requireInspected(String qrCode) {
        String qr = requireQr(qrCode);
        Integer cnt = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM InlineFBRollInspt WHERE RollNameID = ?", Integer.class, qr);
        if (cnt == null || cnt == 0) {
            throw new BadRequestException("Cuộn " + qr + " chưa được khởi tạo kiểm tra. Vui lòng quét lại.");
        }
        return qr;
    }

    /** "...220G/SQM..." -> "220" (giống SP mode 2). */
    static String parseGsm(String productName) {
        if (productName == null) return null;
        String upper = productName.toUpperCase(Locale.ROOT);
        int idx = upper.indexOf("G/SQM");
        if (idx <= 0) return null;
        String before = productName.substring(0, idx).trim();
        int sp = before.lastIndexOf(' ');
        String token = sp >= 0 ? before.substring(sp + 1) : before;
        return token.isEmpty() ? null : token;
    }

    private static Double averagePositive(Double... values) {
        double sum = 0;
        int n = 0;
        for (Double v : values) {
            if (v != null && v > 0) { sum += v; n++; }
        }
        return n == 0 ? null : Math.round(sum / n * 10.0) / 10.0;
    }

    private static Double parseNumber(String value, String field) {
        try {
            return Double.parseDouble(value.replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new BadRequestException("Giá trị phải là số: " + field);
        }
    }

    private static LocalDate parseDate(String s, LocalDate def) {
        if (s == null || s.isBlank()) return def;
        try {
            return LocalDate.parse(s.trim().substring(0, 10));
        } catch (Exception e) {
            throw new BadRequestException("Ngày không hợp lệ (yyyy-MM-dd): " + s);
        }
    }

    private static String cleanImgName(String name) {
        if (name == null) return null;
        String n = name.trim();
        if (n.toLowerCase(Locale.ROOT).endsWith(".jpg")) n = n.substring(0, n.length() - 4);
        if (n.isEmpty()) return null;
        if (!n.matches("[A-Za-z0-9_\\- ]{1,120}")) throw new BadRequestException("Tên ảnh không hợp lệ: " + name);
        return n;
    }

    private static String safeNamePart(String s) {
        if (s == null || s.isBlank()) return "NA";
        String cleaned = s.trim().replaceAll("[^A-Za-z0-9\\-]", "");
        return cleaned.isEmpty() ? "NA" : cleaned;
    }

    private static boolean isJpeg(byte[] b) {
        return b.length > 3 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8 && (b[2] & 0xFF) == 0xFF;
    }

    private static String appendCsv(String current, String add) {
        if (add == null || add.isEmpty()) return current == null ? "" : current;
        if (current == null || current.trim().isEmpty()) return add;
        return current + "," + add;
    }

    private static String removeCsv(String current, String remove) {
        if (current == null || current.isBlank() || remove == null || remove.isBlank()) return current == null ? "" : current;
        String clean = cleanImgName(remove);
        if (clean == null) return current;
        List<String> items = new ArrayList<>(splitCsv(current));
        items.removeIf(x -> x.equalsIgnoreCase(clean));
        return String.join(",", items);
    }

    private static List<String> splitCsv(String s) {
        if (s == null || s.isBlank()) return List.of();
        return Arrays.stream(s.split("[,;]")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }

    private static Double toDouble(Object o) {
        if (o == null) return null;
        if (o instanceof Number n) return n.doubleValue();
        String s = o.toString().trim().replace(',', '.');
        if (s.isEmpty()) return null;
        try { return Double.parseDouble(s); } catch (NumberFormatException e) { return null; }
    }

    private static int toInt(Object o) {
        Double d = toDouble(o);
        return d == null ? 0 : (int) Math.round(d);
    }

    private static Integer toIntOrNull(Object o) {
        Double d = toDouble(o);
        return d == null ? null : (int) Math.round(d);
    }
}
