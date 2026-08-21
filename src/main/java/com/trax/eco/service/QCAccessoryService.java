package com.trax.eco.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.List;
import java.util.Map;

@Service
public class QCAccessoryService {

    private static final Logger logger = LoggerFactory.getLogger(QCAccessoryService.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Tìm kiếm Invoice theo số
     * SP: EXEC InlineAccGetLoadData 66, @invoice
     */
    public List<Map<String, Object>> searchInvoice(String invoiceNumber) {
        try {
            String sql = "EXEC InlineAccGetLoadData 66, ?, '', '', '', '', ''";
            return jdbcTemplate.queryForList(sql, invoiceNumber);
        } catch (Exception e) {
            logger.error("Error in searchInvoice: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Pick các items được chọn
     * SP: EXEC InlineAccGetLoadData 67, @id, @userName, @fac
     */
    public void pickItems(List<String> ids, String userName, String fac) {
        String sql = "EXEC InlineAccGetLoadData 67, ?, ?, ?, '', '', ''";
        if (ids != null) {
            for (String id : ids) {
                try {
                    jdbcTemplate.update(sql, id, userName, fac);
                } catch (Exception e) {
                    logger.error("Error in pickItems for id {}: {}", id, e.getMessage());
                }
            }
        }
    }

    /**
     * Lấy bảng AQL Level theo Customer
     */
    public List<Map<String, Object>> getAQLLevels(String customer) {
        try {
            String cust = (customer != null && !customer.isBlank()) ? customer : "Adidas";
            String sql = "SELECT * FROM AQLLevel WHERE Dept = 'Accessary' AND Customer = ?";
            return jdbcTemplate.queryForList(sql, cust);
        } catch (Exception e) {
            logger.error("Error in getAQLLevels: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Lấy danh sách mã lỗi Defect
     */
    public List<Map<String, Object>> getDefectCodes() {
        try {
            String sql = "SELECT Code, DefectEN, DefectVN FROM ADSDefectManager WHERE Defect = 10";
            return jdbcTemplate.queryForList(sql);
        } catch (Exception e) {
            logger.error("Error in getDefectCodes: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Thêm defect ghi nhận
     * SP: EXEC sp_QCAccAddDefect @id, @code, @qty, @image, @createdBy
     */
    public void addDefect(List<String> ids, String code, int qty, String image, String createdBy) {
        String sql = "EXEC sp_QCAccAddDefect ?, ?, ?, ?, ?";
        if (ids != null) {
            for (String id : ids) {
                try {
                    jdbcTemplate.update(sql, id, code, qty, (image != null ? image : ""), createdBy);
                } catch (Exception e) {
                    logger.error("Error in addDefect for id {}: {}", id, e.getMessage());
                }
            }
        }
    }

    /**
     * Giảm/xóa defect ghi nhận
     * SP: EXEC sp_QCAccRemoveDefect @id, @code
     */
    public void removeDefect(String id, String code) {
        try {
            String sql = "EXEC sp_QCAccRemoveDefect ?, ?";
            jdbcTemplate.update(sql, id, code);
        } catch (Exception e) {
            logger.error("Error in removeDefect: {}", e.getMessage());
        }
    }

    /**
     * Cập nhật kết quả QC (Pass/Fail)
     * SP: EXEC sp_QCAccUpdateResult @id, @result, @remark, @metal, @userName
     */
    public void updateResult(List<String> ids, String result, String remark, int metal, String userName) {
        String sql = "EXEC sp_QCAccUpdateResult ?, ?, ?, ?, ?";
        if (ids != null) {
            for (String id : ids) {
                try {
                    jdbcTemplate.update(sql, id, result, (remark != null ? remark : ""), metal, userName);
                } catch (Exception e) {
                    logger.error("Error in updateResult for id {}: {}", id, e.getMessage());
                }
            }
        }
    }

    /**
     * Cập nhật độ ẩm thực tế
     * SP: EXEC sp_QCAccUpdateHumidity @id, @humidity
     */
    public void updateHumidity(List<String> ids, int humidity) {
        String sql = "EXEC sp_QCAccUpdateHumidity ?, ?";
        if (ids != null) {
            for (String id : ids) {
                try {
                    jdbcTemplate.update(sql, id, humidity);
                } catch (Exception e) {
                    logger.error("Error in updateHumidity for id {}: {}", id, e.getMessage());
                }
            }
        }
    }

    /**
     * Phê duyệt trạng thái (Approval)
     * SP: EXEC InlineAccGetLoadData 75, @name, @userName, @status
     */
    public void approval(List<String> ids, String status, String userName) {
        String sql = "EXEC InlineAccGetLoadData 75, ?, ?, ?, '', '', ''";
        if (ids != null) {
            for (String id : ids) {
                try {
                    jdbcTemplate.update(sql, id, userName, status);
                } catch (Exception e) {
                    logger.error("Error in approval for id {}: {}", id, e.getMessage());
                }
            }
        }
    }

    /**
     * Lấy lịch sử QC
     * SP: EXEC InlineAccGetLoadData 68, 'True', 'qcdailyreport', @fac, @dateFrom, @dateTo
     */
    public List<Map<String, Object>> getHistory(String fac, String dateFrom, String dateTo) {
        try {
            String f = (dateFrom != null) ? dateFrom.replace("-", "") : LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String t = (dateTo != null) ? dateTo.replace("-", "") : LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String sql = "EXEC InlineAccGetLoadData 68, 'True', 'qcdailyreport', ?, ?, ?, ''";
            return jdbcTemplate.queryForList(sql, (fac != null ? fac : ""), f, t);
        } catch (Exception e) {
            logger.error("Error in getHistory: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Lấy chi tiết defect theo ID bản ghi QC
     * SP: EXEC InlineAccGetLoadData 71, @id
     */
    public List<Map<String, Object>> getDefectDetail(String id) {
        try {
            String sql = "EXEC InlineAccGetLoadData 71, ?, '', '', '', '', ''";
            return jdbcTemplate.queryForList(sql, id);
        } catch (Exception e) {
            logger.error("Error in getDefectDetail: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Background refresh danh sách Invoice hôm nay
     * SP: EXEC InlineAccLoadInv @today
     */
    public List<Map<String, Object>> refreshInvoice() {
        try {
            String today = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String sql = "EXEC InlineAccLoadInv ?";
            return jdbcTemplate.queryForList(sql, today);
        } catch (Exception e) {
            logger.warn("InlineAccLoadInv execution notice: {}. Returning empty list.", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * Xóa mềm bản ghi QC
     * SP: EXEC sp_QCAccDeleteInspection @id, @userName
     */
    public void deleteInspection(List<String> ids, String userName) {
        String sql = "EXEC sp_QCAccDeleteInspection ?, ?";
        if (ids != null) {
            for (String id : ids) {
                try {
                    jdbcTemplate.update(sql, id, userName);
                } catch (Exception e) {
                    logger.error("Error in deleteInspection for id {}: {}", id, e.getMessage());
                }
            }
        }
    }
}
