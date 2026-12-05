package com.trax.eco.service;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class F2SReportService implements InitializingBean {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<Map<String, Object>> searchData(String type, String level, String searchPo, LocalDateTime fromDate, LocalDateTime toDate,
            String factoryParam) {
        String query;
        List<Object> argsList = new ArrayList<>();

        String formattedFrom = fromDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));
        String formattedTo = toDate.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS"));

        if ("MANUAL".equalsIgnoreCase(type)) {
            if ("SUMMARY".equalsIgnoreCase(level)) {
                query = "SELECT FacLine, JobNo, PONo, " +
                        "SUM(Qty) AS TotalQty " +
                        "FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                        "WHERE Comment IS NULL ";

                if (searchPo != null && !searchPo.trim().isEmpty()) {
                    query += " AND PONo LIKE ? ";
                    argsList.add("%" + searchPo.trim() + "%");
                } else {
                    query += " AND DateCreate BETWEEN ? AND ? ";
                    argsList.add(formattedFrom);
                    argsList.add(formattedTo);
                }

                if (factoryParam != null && !factoryParam.trim().isEmpty()) {
                    query += " AND FacLine LIKE ? ";
                    argsList.add(factoryParam.trim() + "%");
                }

                query += " GROUP BY FacLine, JobNo, PONo " +
                         " ORDER BY FacLine, JobNo, PONo DESC";

            } else {
                query = "SELECT TOP 1000 a.FacLine, a.JobNo, a.PONo, a.Color, a.Size, b.Sizx, a.Qty, " +
                        "a.Exporter, a.SignExporter, a.Importer, a.SignImporter, a.DateCreate, a.DateExport, a.RecNo " +
                        "FROM (SELECT TOP 1000 FacLine, JobNo, PONo, Color, Size, Qty, Exporter, SignExporter, Importer, SignImporter, DateCreate, DateExport, RecNo " +
                        "      FROM dbo.InlineFGsWHImportSewing WITH (NOLOCK) " +
                        "      WHERE Comment IS NULL ";

                if (searchPo != null && !searchPo.trim().isEmpty()) {
                    query += " AND PONo LIKE ? ";
                    argsList.add("%" + searchPo.trim() + "%");
                } else {
                    query += " AND DateCreate BETWEEN ? AND ? ";
                    argsList.add(formattedFrom);
                    argsList.add(formattedTo);
                }

                if (factoryParam != null && !factoryParam.trim().isEmpty()) {
                    query += " AND FacLine LIKE ? ";
                    argsList.add(factoryParam.trim() + "%");
                }

                query += " ORDER BY DateCreate DESC) a LEFT JOIN dbo.sahasm b WITH (NOLOCK) ON a.JobNo = b.OrderNo AND a.Size = b.SizeID AND a.Color = b.ColorID";
            }

        } else if ("AUTO".equalsIgnoreCase(type)) {
            if ("SUMMARY".equalsIgnoreCase(level)) {
                query = "SELECT Factory, PONo, " +
                        "SUM(PackedQty) AS TotalPackedQty, " +
                        "COUNT(Id) AS TotalCartons " +
                        "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                        "WHERE IsActive = 1 ";

                if (searchPo != null && !searchPo.trim().isEmpty()) {
                    query += " AND PONo LIKE ? ";
                    argsList.add("%" + searchPo.trim() + "%");
                } else {
                    query += " AND SysCreateDate BETWEEN ? AND ? ";
                    argsList.add(formattedFrom);
                    argsList.add(formattedTo);
                }

                if (factoryParam != null && !factoryParam.trim().isEmpty()) {
                    query += " AND Factory LIKE ? ";
                    argsList.add(factoryParam.trim() + "%");
                }

                query += " GROUP BY Factory, PONo ORDER BY Factory, PONo DESC";

            } else {
                query = "SELECT TOP 1000 Id, Factory, PONo, ManuSize, CTNSeriNo, PackedQty, PlasticCode, " +
                        "CreatedBy, SysCreateDate, Ext1, CTNBarCode, TypePartition, TypePacking, AgvGet, AgvPick, " +
                        "CASE WHEN IsActive = 1 THEN '' ELSE 'Delete' END as IsActive " +
                        "FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " +
                        "WHERE 1=1 ";

                if (searchPo != null && !searchPo.trim().isEmpty()) {
                    query += " AND PONo LIKE ? ";
                    argsList.add("%" + searchPo.trim() + "%");
                } else {
                    query += " AND SysCreateDate BETWEEN ? AND ? ";
                    argsList.add(formattedFrom);
                    argsList.add(formattedTo);
                }

                if (factoryParam != null && !factoryParam.trim().isEmpty()) {
                    query += " AND Factory LIKE ? ";
                    argsList.add(factoryParam.trim() + "%");
                }

                query += " ORDER BY SysCreateDate DESC";
            }
        } else {
            throw new IllegalArgumentException("Hình thức giao hàng không hợp lệ (Type invalid)");
        }

        return jdbcTemplate.queryForList(query, argsList.toArray());
    }

    public byte[] generateExcelReport(String type, String level, String searchPo, LocalDateTime fromDate, LocalDateTime toDate,
            String factoryParam) throws IOException {
        List<Map<String, Object>> rows = searchData(type, level, searchPo, fromDate, toDate, factoryParam);
        String[] columns;

        if ("MANUAL".equalsIgnoreCase(type)) {
            if ("SUMMARY".equalsIgnoreCase(level)) {
                columns = new String[] { "FacLine", "JobNo", "PONo", "TotalQty" };
            } else {
                columns = new String[] { "FacLine", "JobNo", "PONo", "Color", "Size", "Sizx", "Qty",
                        "Exporter", "SignExporter", "Importer", "SignImporter", "DateCreate", "DateExport", "RecNo" };
            }
        } else {
            if ("SUMMARY".equalsIgnoreCase(level)) {
                columns = new String[] { "Factory", "PONo", "TotalPackedQty", "TotalCartons" };
            } else {
                columns = new String[] { "Id", "Factory", "PONo", "ManuSize", "CTNSeriNo", "PackedQty", "PlasticCode",
                        "CreatedBy", "SysCreateDate", "Ext1", "CTNBarCode", "TypePartition", "TypePacking", "AgvGet",
                        "AgvPick", "IsActive" };
            }
        }

        try (Workbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = workbook.createSheet("F2S_" + type);

            // Styling Header
            Row headerRow = sheet.createRow(0);
            CellStyle headerStyle = workbook.createCellStyle();
            Font font = workbook.createFont();
            font.setBold(true);
            headerStyle.setFont(font);
            headerStyle.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            for (int i = 0; i < columns.length; i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(columns[i]);
                cell.setCellStyle(headerStyle);
            }

            // Write Data
            int rowIdx = 1;
            for (Map<String, Object> rowMap : rows) {
                Row row = sheet.createRow(rowIdx++);
                for (int colIdx = 0; colIdx < columns.length; colIdx++) {
                    Object val = rowMap.get(columns[colIdx]);
                    if (val != null) {
                        row.createCell(colIdx).setCellValue(val.toString());
                    }
                }
            }

            for (int i = 0; i < columns.length; i++) {
                sheet.autoSizeColumn(i);
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }

    public void updateDetail(String type, String id, Map<String, Object> data) {
        if (data == null || data.isEmpty()) return;
        List<Object> args = new ArrayList<>();
        StringBuilder sql = new StringBuilder("UPDATE ");
        
        if ("AUTO".equalsIgnoreCase(type)) {
            sql.append("dbo.EnlineAgvDataCapture SET ");
        } else if ("MANUAL".equalsIgnoreCase(type)) {
            sql.append("dbo.InlineFGsWHImportSewing SET ");
        } else {
            throw new IllegalArgumentException("Type không hợp lệ");
        }
        
        boolean first = true;
        for (Map.Entry<String, Object> entry : data.entrySet()) {
            if (entry.getKey().equalsIgnoreCase("Id") || entry.getKey().equalsIgnoreCase("RecNo") || entry.getKey().equalsIgnoreCase("IsActive") || entry.getKey().equalsIgnoreCase("SysCreateDate")) {
                continue;
            }
            if (!first) sql.append(", ");
            sql.append(entry.getKey()).append(" = ?");
            args.add(entry.getValue());
            first = false;
        }
        
        if (first) return;
        
        if ("AUTO".equalsIgnoreCase(type)) {
            sql.append(" WHERE Id = ?");
        } else {
            sql.append(" WHERE RecNo = ?");
        }
        args.add(id);
        
        jdbcTemplate.update(sql.toString(), args.toArray());
    }

    public void deleteDetail(String type, String id, String username) {
        if ("AUTO".equalsIgnoreCase(type)) {
            jdbcTemplate.update("UPDATE dbo.EnlineAgvDataCapture SET IsActive = 0 WHERE Id = ?", id);
        } else if ("MANUAL".equalsIgnoreCase(type)) {
            String deleteSignature = "Deletedby:" + username + "-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
            jdbcTemplate.update("UPDATE dbo.InlineFGsWHImportSewing SET Comment = ? WHERE RecNo = ?", deleteSignature, id);
        } else {
            throw new IllegalArgumentException("Type không hợp lệ");
        }
    }

    @Override
    public void afterPropertiesSet() throws Exception {
        try {
            String sql = "IF NOT EXISTS (SELECT * FROM sysobjects WHERE name='SystemConfigs' AND xtype='U') " +
                         "CREATE TABLE dbo.SystemConfigs (" +
                         "ConfigKey VARCHAR(50) PRIMARY KEY, " +
                         "ConfigValue NVARCHAR(MAX))";
            jdbcTemplate.execute(sql);
        } catch (Exception e) {
            System.err.println("Warning: Could not create SystemConfigs table: " + e.getMessage());
        }
    }

    public String getEditableColumnsSetting() {
        try {
            List<String> values = jdbcTemplate.queryForList("SELECT ConfigValue FROM dbo.SystemConfigs WHERE ConfigKey = 'F2S_EDIT_COLS'", String.class);
            if (!values.isEmpty() && values.get(0) != null) {
                return values.get(0);
            }
        } catch (Exception e) {
            System.err.println("Warning: Could not read F2S_EDIT_COLS setting: " + e.getMessage());
        }
        return "packedqty,comment,ext1"; // default if missing
    }

    public void setEditableColumnsSetting(String value) {
        String sql = "IF EXISTS (SELECT * FROM dbo.SystemConfigs WHERE ConfigKey = 'F2S_EDIT_COLS') " +
                     "UPDATE dbo.SystemConfigs SET ConfigValue = ? WHERE ConfigKey = 'F2S_EDIT_COLS' " +
                     "ELSE " +
                     "INSERT INTO dbo.SystemConfigs (ConfigKey, ConfigValue) VALUES ('F2S_EDIT_COLS', ?)";
        jdbcTemplate.update(sql, value, value);
    }
}
