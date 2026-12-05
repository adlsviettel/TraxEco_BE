package com.trax.eco.service;

import com.trax.eco.dto.PendingPoOutputDTO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

@Service
public class PendingPoService {

    private static final Logger logger = LoggerFactory.getLogger(PendingPoService.class);

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<PendingPoOutputDTO> getPendingPosByFactory(String factory) {
        String filterFactory = (factory != null && !factory.trim().isEmpty() && !"ALL".equalsIgnoreCase(factory.trim())) 
                ? factory.trim() : null;

        String sql = 
            "SELECT " +
            "    xb.FacLine AS facLine, " +
            "    xb.JobNo AS jobNo, " +
            "    xb.Po_No AS poNo, " +
            "    xb.CustNo AS custNo, " +
            "    SUM(xb.Qty) AS totalOrderQty, " +
            "    SUM(xb.SumOutput) AS totalOutputQty, " +
            "    SUM(xb.Qty - xb.SumOutput) AS balanceQty, " +
            "    CONVERT(NVARCHAR, MAX(xb.MaxScanDate), 120) AS lastScanDate, " +
            "    CONVERT(NVARCHAR, MIN(spmk.MinSpmkDate), 120) AS firstSpmkScanDate, " +
            "    CONVERT(NVARCHAR, MAX(spmk.MaxSpmkDate), 120) AS lastSpmkScanDate " +
            "FROM ( " +
            "    SELECT " +
            "        zz.Po_No, " +
            "        zz.JobNo, " +
            "        zz.JobDetId, " +
            "        zz.ColorId, " +
            "        zz.SizeId, " +
            "        zz.CustNo, " +
            "        ISNULL(zz.Qty, 0) AS Qty, " +
            "        ISNULL(zw.SumOutput, 0) AS SumOutput, " +
            "        zw.FacLine, " +
            "        zw.MaxScanDate " +
            "    FROM ( " +
            "        SELECT a2.OrderNo, a2.ShipNo, a2.Dim3ID, a2.Color, a2.Sizx, a2.Dim3, a2.Qty, " +
            "               b2.JobNo, b2.JobDetId, b2.ColorId, b2.SizeId, b2.InseamId, b2.UPC_Code, " +
            "               b2.Po_No, b2.Country, b2.TtlQty, b2.CustNo, b2.OrderDetId " +
            "        FROM sahasm a2 WITH (NOLOCK) " +
            "        RIGHT JOIN ( " +
            "            SELECT a1.JobNo, a1.JobDetId, a1.ColorId, a1.SizeId, a1.InseamId, a1.UPC_Code, " +
            "                   b1.OrderDetId, b1.OrderShpmtId, b1.Po_No, b1.Country, b1.Origin, b1.Label, " +
            "                   b1.Handtag, b1.Customer_Order, b1.TtlQty, b1.CustNo " +
            "            FROM Tx_SP_JobDet_UPC a1 WITH (NOLOCK) " +
            "            LEFT JOIN Tx_SP_JobDet b1 WITH (NOLOCK) ON a1.JobNo = b1.JobNo AND a1.JobDetId = b1.JobDetId " +
            "            WHERE b1.Cust_Shipment BETWEEN CONVERT(NVARCHAR, DATEADD(DAY, -180, GETDATE()), 101) AND CONVERT(NVARCHAR, DATEADD(DAY, +280, GETDATE()), 101) " +
            "              AND a1.UPC_Code != '' " +
            "        ) b2 ON a2.OrderNo = b2.JobNo AND a2.ShipNo = b2.OrderShpmtId AND a2.ColorID = b2.ColorId AND a2.SizeID = b2.SizeId " +
            "    ) zz " +
            "    INNER JOIN ( " +
            "        SELECT JobNo, JobDetId, ColorId, SizeId, SUM(Qty) AS SumOutput, FacLine, MAX(FDDate) AS MaxScanDate " +
            "        FROM Tx_SP_FoldCheck WITH (NOLOCK) " +
            "        WHERE FDDate BETWEEN CONVERT(NVARCHAR, DATEADD(DAY, -90, GETDATE()), 101) AND CONVERT(NVARCHAR, DATEADD(DAY, 0, GETDATE()), 101) " +
            "          AND Type IN (1, 3) " +
            "          AND (? IS NULL OR LEFT(FacLine, LEN(?)) = ?) " +
            "        GROUP BY JobNo, JobDetId, ColorId, SizeId, FacLine " +
            "    ) zw ON zz.OrderNo = zw.JobNo AND zz.JobDetId = zw.JobDetId AND zz.ColorId = zw.ColorId AND zz.SizeId = zw.SizeId " +
            ") xb " +
            "LEFT JOIN ( " +
            "    SELECT PONO, MIN(UPD_DATE) AS MinSpmkDate, MAX(UPD_DATE) AS MaxSpmkDate " +
            "    FROM ScanBarcodesew WITH (NOLOCK) " +
            "    WHERE UPD_DATE IS NOT NULL AND PONO IS NOT NULL AND PONO != '' " +
            "    GROUP BY PONO " +
            ") spmk ON xb.Po_No = spmk.PONO " +
            "GROUP BY xb.FacLine, xb.Po_No, xb.JobNo, xb.CustNo " +
            "HAVING SUM(xb.SumOutput) > 0 " +
            "   AND SUM(xb.Qty - xb.SumOutput) > 0 " +
            "   AND MAX(xb.MaxScanDate) >= DATEADD(DAY, -7, GETDATE()) " +
            "ORDER BY xb.FacLine, MAX(xb.MaxScanDate) DESC";

        try {
            return jdbcTemplate.query(sql, (rs, rowNum) -> mapRowToPendingPo(rs), filterFactory, filterFactory, filterFactory);
        } catch (Exception e) {
            logger.error("Error executing getPendingPosByFactory with factory={}: {}", filterFactory, e.getMessage(), e);
            return new ArrayList<>();
        }
    }

    public List<String> getAvailableFactories() {
        String sql = "SELECT DISTINCT Factory FROM (" +
                     "    SELECT CASE WHEN CHARINDEX('-', FacLine) > 0 THEN LEFT(FacLine, CHARINDEX('-', FacLine)-1) " +
                     "                ELSE LEFT(LTRIM(RTRIM(FacLine)), 2) END AS Factory " +
                     "    FROM dbo.Tx_SP_FoldCheck WITH (NOLOCK) " +
                     "    WHERE FacLine IS NOT NULL AND LEN(LTRIM(RTRIM(FacLine))) >= 2 " +
                     "      AND FDDate >= CONVERT(NVARCHAR, DATEADD(DAY, -90, GETDATE()), 101) " +
                     "    UNION " +
                     "    SELECT LEFT(LTRIM(RTRIM(FacLine)), 2) AS Factory " +
                     "    FROM dbo.cpdtlsdays WITH (NOLOCK) " +
                     "    WHERE FacLine IS NOT NULL AND LEN(LTRIM(RTRIM(FacLine))) >= 2 " +
                     "      AND ProDate >= DATEADD(DAY, -90, GETDATE()) " +
                     ") t WHERE Factory IS NOT NULL AND LEN(LTRIM(RTRIM(Factory))) >= 2 " +
                     "ORDER BY Factory";
        try {
            List<String> factories = jdbcTemplate.queryForList(sql, String.class);
            return factories != null ? factories : new ArrayList<>();
        } catch (Exception e) {
            logger.error("Error fetching available factories from DB: {}", e.getMessage(), e);
            return new ArrayList<>();
        }
    }

    private PendingPoOutputDTO mapRowToPendingPo(ResultSet rs) throws SQLException {
        PendingPoOutputDTO dto = new PendingPoOutputDTO();
        dto.setFacLine(rs.getString("facLine"));
        dto.setJobNo(rs.getString("jobNo"));
        dto.setPoNo(rs.getString("poNo"));
        dto.setCustNo(rs.getString("custNo"));
        dto.setTotalOrderQty(rs.getLong("totalOrderQty"));
        dto.setTotalOutputQty(rs.getLong("totalOutputQty"));
        dto.setBalanceQty(rs.getLong("balanceQty"));
        dto.setLastScanDate(rs.getString("lastScanDate"));
        dto.setFirstSpmkScanDate(rs.getString("firstSpmkScanDate"));
        dto.setLastSpmkScanDate(rs.getString("lastSpmkScanDate"));
        dto.calculateCompletionRate();
        return dto;
    }
}
