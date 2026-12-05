package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class F2SDeliveryHistoryService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /**
     * Get manual delivery history from InlineFGsWHImportSewing
     * Filters: FacLine = factory (from JWT), Comment IS NULL, DateCreate range, optional PONo
     */
    public Map<String, Object> getManualHistory(
            String factory, String fromDate, String toDate, String poNo, int page, int size) {

        StringBuilder whereClause = new StringBuilder(" WHERE a.Comment IS NULL");
        List<Object> params = new ArrayList<>();

        if (factory != null && !factory.isBlank()) {
            whereClause.append(" AND a.FacLine = ?");
            params.add(factory.trim());
        }
        if (fromDate != null && !fromDate.isBlank()) {
            whereClause.append(" AND CAST(a.DateCreate AS DATE) >= ?");
            params.add(fromDate);
        }
        if (toDate != null && !toDate.isBlank()) {
            whereClause.append(" AND CAST(a.DateCreate AS DATE) <= ?");
            params.add(toDate);
        }
        if (poNo != null && !poNo.isBlank()) {
            whereClause.append(" AND RTRIM(a.PONo) LIKE ?");
            params.add("%" + poNo.trim());
        }

        // 1. Get total count
        String countSql = "SELECT COUNT(*) FROM dbo.InlineFGsWHImportSewing a WITH (NOLOCK) " +
                "LEFT JOIN dbo.sahasm b WITH (NOLOCK) ON a.JobNo = b.OrderNo AND a.Size = b.SizeID " +
                whereClause.toString();
        Integer totalElements = jdbcTemplate.queryForObject(countSql, Integer.class, params.toArray());
        if (totalElements == null) totalElements = 0;

        // 2. Get paginated data
        StringBuilder sql = new StringBuilder("""
                WITH CTE AS (
                    SELECT a.FacLine, a.JobNo, a.PONo, a.Size, a.Qty,
                           a.Importer, a.SignImporter, a.Exporter, a.SignExporter,
                           a.DateCreate, a.DateExport, a.Remark, a.IdPart, b.Sizx,
                           ROW_NUMBER() OVER (ORDER BY a.DateCreate DESC) as RowNum
                    FROM dbo.InlineFGsWHImportSewing a WITH (NOLOCK)
                    LEFT JOIN dbo.sahasm b WITH (NOLOCK)
                        ON a.JobNo = b.OrderNo AND a.Size = b.SizeID
                """);
        
        sql.append(whereClause.toString()).append(")\n");
        sql.append("SELECT * FROM CTE WHERE RowNum BETWEEN ? AND ?");

        // Calculate offset boundaries (1-indexed for ROW_NUMBER)
        int startRow = (page - 1) * size + 1;
        int endRow = page * size;
        params.add(startRow);
        params.add(endRow);

        List<Map<String, Object>> data = jdbcTemplate.queryForList(sql.toString(), params.toArray());

        return Map.of(
                "content", data,
                "totalElements", totalElements,
                "page", page,
                "size", size
        );
    }

    /**
     * Get auto delivery history from EnlineAgvDataCapture
     * Filters: Factory = factory (from JWT), IsActive = 1, SysCreateDate range, optional PONo
     */
    public Map<String, Object> getAutoHistory(
            String factory, String fromDate, String toDate, String poNo, int page, int size) {

        StringBuilder whereClause = new StringBuilder(" WHERE IsActive = 1");
        List<Object> params = new ArrayList<>();

        if (factory != null && !factory.isBlank()) {
            whereClause.append(" AND Factory = ?");
            params.add(factory.trim());
        }
        if (fromDate != null && !fromDate.isBlank()) {
            whereClause.append(" AND CAST(SysCreateDate AS DATE) >= ?");
            params.add(fromDate);
        }
        if (toDate != null && !toDate.isBlank()) {
            whereClause.append(" AND CAST(SysCreateDate AS DATE) <= ?");
            params.add(toDate);
        }
        if (poNo != null && !poNo.isBlank()) {
            whereClause.append(" AND RTRIM(PONo) LIKE ?");
            params.add("%" + poNo.trim());
        }

        // 1. Get total count
        String countSql = "SELECT COUNT(*) FROM dbo.EnlineAgvDataCapture WITH (NOLOCK) " + whereClause.toString();
        Integer totalElements = jdbcTemplate.queryForObject(countSql, Integer.class, params.toArray());
        if (totalElements == null) totalElements = 0;

        // 2. Get paginated data
        StringBuilder sql = new StringBuilder("""
                WITH CTE AS (
                    SELECT Id, Factory, PONo, ManuSize, PackedQty,
                           PlasticCode, CreatedBy, SysCreateDate, CTNBarCode, TypePartition,
                           ROW_NUMBER() OVER (ORDER BY SysCreateDate DESC) as RowNum
                    FROM dbo.EnlineAgvDataCapture WITH (NOLOCK)
                """);
        
        sql.append(whereClause.toString()).append(")\n");
        sql.append("SELECT * FROM CTE WHERE RowNum BETWEEN ? AND ?");

        // Calculate offset boundaries
        int startRow = (page - 1) * size + 1;
        int endRow = page * size;
        params.add(startRow);
        params.add(endRow);

        List<Map<String, Object>> data = jdbcTemplate.queryForList(sql.toString(), params.toArray());

        return Map.of(
                "content", data,
                "totalElements", totalElements,
                "page", page,
                "size", size
        );
    }
}
