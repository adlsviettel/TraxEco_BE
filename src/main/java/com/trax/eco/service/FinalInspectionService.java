package com.trax.eco.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.ArrayList;

@Service
public class FinalInspectionService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    public List<Map<String, Object>> getPackingLists(String search, String searchType) {
        // Optimized query replacing InlineFGsWHPkListComplnssLink SP
        // Using CTEs for better performance than temporary tables #TempA, #TempZ etc.
        String sql = "DECLARE @dayback int = -270; " +
            "DECLARE @dateLimit datetime = DATEADD(day, @dayback, GETDATE()); " +
            ";WITH CTE_Z AS (" +
            "    SELECT PlanRefNo, PONo, SUM(CASE WHEN InsPickCTN ='*' THEN 1 ELSE 0 END) AS InsPickCTN, SUM(CASE WHEN InsGetCTN ='*' THEN 1 ELSE 0 END) AS InsGetCTN " +
            "    FROM dbo.InlineFGsWHPkList WITH(NOLOCK) " +
            "    WHERE SysCreateDate >= @dateLimit " +
            "    GROUP BY PlanRefNo, PONo " +
            "), " +
            "CTE_A AS (" +
            "    SELECT az1.PlanRefNo, az1.PONo, az1.ReqCTNQty, " +
            "           ISNULL(az2.CTNInFGs, 0) AS CTNInFGs, " +
            "           ROUND(ISNULL(az2.CTNInFGs, 0) * 100.0 / NULLIF(az1.ReqCTNQty, 0), 0) AS Percnt " +
            "    FROM (" +
            "        SELECT PlanRefNo, PONo, COUNT(DISTINCT CTNSeriNo) AS ReqCTNQty " +
            "        FROM dbo.InlineFGsWHPkList WITH(NOLOCK) " +
            "        WHERE SysCreateDate >= @dateLimit " +
            "        GROUP BY PlanRefNo, PONo " +
            "    ) az1 " +
            "    LEFT JOIN (" +
            "        SELECT a.PlanRefNo, a.PONo, COUNT(DISTINCT b.CTNBarCode) AS CTNInFGs " +
            "        FROM dbo.InlineFGsWHCTNMaster b WITH(NOLOCK) " +
            "        INNER JOIN dbo.InlineFGsWHPkList a WITH(NOLOCK) ON b.CTNSeriNo = a.CTNSeriNo " +
            "        WHERE b.SysCreateDate >= @dateLimit AND (b.ShipStatus IS NULL) AND a.SysCreateDate >= @dateLimit " +
            "        GROUP BY a.PlanRefNo, a.PONo " +
            "    ) az2 ON az1.PlanRefNo = az2.PlanRefNo AND az1.PONo = az2.PONo " +
            "), " +
            "CTE_X AS (" +
            "    SELECT PlanRefNo, PONo, ReqCTNQty, CTNInFGs, ISNULL(Percnt, 0) AS Percnt " +
            "    FROM CTE_A WHERE ReqCTNQty >= CTNInFGs " +
            "), " +
            "CTE_Y AS (" +
            "    SELECT z.PlanRefNo, z.PONo, x.CTNInsResult " +
            "    FROM CTE_Z z " +
            "    LEFT JOIN (" +
            "        SELECT PONo, PkListRef, CTNInsResult FROM (" +
            "            SELECT PONo, PkListRef, CTNInsResult, ROW_NUMBER() OVER(PARTITION BY PONo, PkListRef ORDER BY RecNo DESC) AS Rnum " +
            "            FROM dbo.InlineFGsWHFinInsHis WITH(NOLOCK) " +
            "            WHERE SysCreateDate > DATEADD(day, -180, GETDATE()) " +
            "        ) a WHERE a.Rnum = 1 " +
            "    ) x ON z.PlanRefNo = x.PkListRef AND z.PONo = x.PONo " +
            "), " +
            "CTE_H AS (" +
            "    SELECT PlanRefNo, PONo, " +
            "           CASE WHEN InsPickCTN = 0 THEN NULL ELSE '*' END AS PickCTN_H, " +
            "           CASE WHEN (InsPickCTN = 0 OR InsGetCTN = 0) THEN NULL " +
            "                WHEN InsPickCTN > InsGetCTN THEN 'M' ELSE '*' END AS MisCTN " +
            "    FROM CTE_Z " +
            "), " +
            "CTE_R AS (" +
            "    SELECT InvNo, PONo, SchExFactory, DateDis FROM (" +
            "        SELECT InvNo, PONo, SchExFactory, " +
            "               CASE WHEN DATEDIFF(day, GETDATE(), SchExFactory) >= -6 THEN DATEDIFF(day, GETDATE(), SchExFactory) ELSE 1000 END AS DateDis, " +
            "               ROW_NUMBER() OVER(PARTITION BY PONo ORDER BY (CASE WHEN DATEDIFF(day, GETDATE(), SchExFactory) >= -6 THEN DATEDIFF(day, GETDATE(), SchExFactory) ELSE 1000 END) ASC) AS RNum " +
            "        FROM dbo.InlineFGPlanLoad WITH(NOLOCK) " +
            "        WHERE Comment2 IN ('New','Rev') AND SysCreatedDate >= DATEADD(day, -30, GETDATE()) " +
            "    ) z WHERE z.RNum = 1 " +
            ") " +
            "SELECT " +
            "    tx.PlanRefNo AS PkListRef, tx.PONo, tx.ReqCTNQty AS ReqQty, tx.ReqCTNQty AS OrderQty, " +
            "    tx.CTNInFGs AS InQty, tx.Percnt AS Compl, " +
            "    ISNULL(ty.CTNInsResult, '') AS C1, " +
            "    ISNULL(th.PickCTN_H, '') AS C2, " +
            "    ISNULL(th.MisCTN, '') AS C3, " +
            "    CONVERT(VARCHAR(10), tr.SchExFactory, 120) AS Date " +
            "FROM CTE_X tx " +
            "LEFT JOIN CTE_Y ty ON tx.PlanRefNo = ty.PlanRefNo AND tx.PONo = ty.PONo " +
            "LEFT JOIN CTE_H th ON tx.PlanRefNo = th.PlanRefNo AND tx.PONo = th.PONo " +
            "LEFT JOIN CTE_R tr ON RIGHT(tx.PONo, LEN(tr.PONo)) = tr.PONo " +
            "ORDER BY tr.SchExFactory DESC, tx.Percnt DESC";

        return jdbcTemplate.queryForList(sql);
    }

    public List<Map<String, Object>> getCartonDetails(String poNo, String refNo) {
        // Optimized query replacing InlineFGsWHPkLCTNFulDetlLnk_1 SP
        // Using CTEs for better performance than temporary tables #TempT, #TempTz
        String sql = ";WITH CTE_T AS (" +
            "    SELECT CTNSeriNo, " +
            "           BuyerItem + '::' + STUFF(( " +
            "               SELECT DISTINCT ', ' + CustSize + ':' + CONVERT(nvarchar, PackedQty) " +
            "               FROM dbo.InlineFGsWHPkList b WITH(NOLOCK) " +
            "               WHERE b.CTNSeriNo = a.CTNSeriNo AND b.PONo = a.PONo " +
            "               FOR XML PATH('') " +
            "           ), 1, 2, '') AS CustSize " +
            "    FROM dbo.InlineFGsWHPkList a WITH(NOLOCK) " +
            "    WHERE PONo = ? " +
            "    GROUP BY CTNSeriNo, BuyerItem, PONo " +
            "), " +
            "CTE_TZ AS (" +
            "    SELECT DISTINCT a.CTNSeriNo AS LsCTNCod, " +
            "           a.PONo, " +
            "           CASE WHEN LEN(b.RecNo) > 0 THEN NULL ELSE 'n-i' END AS RecNo, " +
            "           a.CTNNo, " +
            "           a.InsPickCTN, " +
            "           b.CTNInsResult, " +
            "           b.CTNLocation, " +
            "           a.InsGetCTN AS CTNGetInspt " + // Defaulting to False bool logic
            "    FROM dbo.InlineFGsWHPkList a WITH(NOLOCK) " +
            "    LEFT JOIN dbo.InlineFGsWHCTNMaster b WITH(NOLOCK) ON b.CTNSeriNo = a.CTNSeriNo AND b.PONo = a.PONo " +
            "    WHERE a.PONo = ? " +
            ") " +
            "SELECT tz.LsCTNCod, tz.PONo, tz.RecNo, tz.CTNNo, tz.InsPickCTN, tz.CTNInsResult, tz.CTNLocation, tz.CTNGetInspt, t.CustSize " +
            "FROM CTE_TZ tz " +
            "INNER JOIN CTE_T t ON tz.LsCTNCod = t.CTNSeriNo " +
            "ORDER BY t.CTNSeriNo ASC";

        // Query requires PONo twice, one for CTE_T and one for CTE_TZ
        return jdbcTemplate.queryForList(sql, poNo, poNo);
    }

        @Transactional
    @SuppressWarnings("unchecked")
    public void submitQA(Map<String, Object> payload) {
        String poNo = (String) payload.get("poNo");
        String pkListRef = (String) payload.get("pkListRef");
        String result = (String) payload.get("result");
        String inspector = (String) payload.get("inspector");

        // 1. Pick CTN - QA/QC chon thung
        if ("PickCTN".equalsIgnoreCase(result)) {
            List<String> ctnList = (List<String>) payload.get("ctnList");
            if (ctnList != null && !ctnList.isEmpty()) {
                for (String ctn : ctnList) {
                    // Toggle: neu da co '*' thi xoa, neu chua co thi dat '*'
                    jdbcTemplate.update("UPDATE dbo.InlineFGsWHPkList SET InsPickCTN = CASE WHEN ISNULL(InsPickCTN,'') = '*' THEN NULL ELSE '*' END WHERE PONo = ? AND CTNSeriNo = ?", poNo, ctn);
                }
            }
            return;
        }

        // 2. Final Get - Kho nhan thung
        if ("FinalGet".equalsIgnoreCase(result)) {
            List<String> ctnList = (List<String>) payload.get("ctnList");
            if (ctnList != null && !ctnList.isEmpty()) {
                for (String ctn : ctnList) {
                    // Toggle: neu da co '*' thi xoa, neu chua co thi dat '*'
                    jdbcTemplate.update("UPDATE dbo.InlineFGsWHPkList SET InsGetCTN = CASE WHEN ISNULL(InsGetCTN,'') = '*' THEN NULL ELSE '*' END WHERE PONo = ? AND CTNSeriNo = ?", poNo, ctn);
                }
            }
            return;
        }

        // 3. PASS / FAIL - QA phe duyet
        String resultChar = "PASS".equalsIgnoreCase(result) ? "P" : "F";
        boolean isFullPO = (Boolean) payload.getOrDefault("isFullPO", true);

        if (isFullPO) {
            jdbcTemplate.update("UPDATE dbo.InlineFGsWHCTNMaster SET CTNInsResult = ? WHERE PONo = ?", resultChar, poNo);
            jdbcTemplate.update("INSERT INTO dbo.InlineFGsWHFinInsHis (SysCreateDate, PkListRef, PONo, PickCTN, LotorFull, CTNInsResult, CreatedBy) VALUES (GETDATE(), ?, ?, NULL, 'F', ?, ?)", pkListRef, poNo, resultChar, inspector);
        } else {
            List<String> ctnList = (List<String>) payload.get("ctnList");
            if (ctnList == null || ctnList.isEmpty()) {
                throw new RuntimeException("Chua chon thung nao.");
            }
            for (String ctn : ctnList) {
                jdbcTemplate.update("UPDATE dbo.InlineFGsWHCTNMaster SET CTNInsStatus = ? WHERE PONo = ? AND CTNBarCode LIKE '%' + ? + '%'", resultChar, poNo, ctn);
            }
            jdbcTemplate.update("INSERT INTO dbo.InlineFGsWHFinInsHis (SysCreateDate, PkListRef, PONo, PickCTN, LotorFull, CTNInsResult, CreatedBy) VALUES (GETDATE(), ?, ?, NULL, 'L', ?, ?)", pkListRef, poNo, resultChar, inspector);
        }
    }

    // === Final Comment ===
    public Map<String, Object> getFinalComment(String poNo) {
        String sql = "SELECT TOP 1 PONo, Final, Comment1, RecNo FROM dbo.InlineFGsWHFinCMT WHERE PONo = ? ORDER BY RecNo DESC";
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(sql, poNo);
        if (rows.isEmpty()) {
            return Map.of("PONo", poNo, "Final", "", "Comment1", "");
        }
        Map<String, Object> row = rows.get(0);
        return Map.of("PONo", poNo, "Final", row.getOrDefault("Final", ""), "Comment1", row.getOrDefault("Comment1", ""), "RecNo", row.getOrDefault("RecNo", ""));
    }

    @Transactional
    public void saveFinalComment(Map<String, Object> payload) {
        String poNo = (String) payload.get("poNo");
        String finalStatus = (String) payload.getOrDefault("finalStatus", "");
        String comment = (String) payload.getOrDefault("comment", "");
        String checkSql = "SELECT TOP 1 RecNo FROM dbo.InlineFGsWHFinCMT WHERE PONo = ? ORDER BY RecNo DESC";
        List<Map<String, Object>> existing = jdbcTemplate.queryForList(checkSql, poNo);
        if (!existing.isEmpty()) {
            String recNo = existing.get(0).get("RecNo").toString();
            jdbcTemplate.update("UPDATE dbo.InlineFGsWHFinCMT SET Final = ?, Comment1 = ? WHERE PONo = ? AND RecNo = ?", finalStatus, comment, poNo, recNo);
        } else {
            jdbcTemplate.update("INSERT INTO dbo.InlineFGsWHFinCMT (PONo, Final, Comment1) VALUES (?, ?, ?)", poNo, finalStatus, comment);
        }
    }
}