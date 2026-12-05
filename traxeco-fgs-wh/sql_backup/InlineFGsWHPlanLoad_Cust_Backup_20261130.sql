CREATE PROC [dbo].[InlineFGsWHPlanLoad_Cust]  -- exec InlineFGsWHPlanLoad_Cust '20260422','Adidas'
@MCutOfTime NVARCHAR(10),
@Cust NVARCHAR(10)
AS
BEGIN
	SET NOCOUNT ON;

	DECLARE @vCurrent_D_3Y DATE = DATEADD(yy, DATEDIFF(yy, 0, DATEADD(YEAR, -3, GETDATE())), 0)
	
	IF(@Cust = 'Adidas')
	BEGIN
		---------------------------------------- link with SCAN table[0]
		-- 1. saoship filter
		SELECT DISTINCT CAST(LotRef AS NVARCHAR(50)) AS LotRef
		INTO #TempA_Filter
		FROM dbo.saoship WITH(NOLOCK)
		WHERE CAST(ShipDate AS DATE) >= DATEADD(DAY,-365,GETDATE()) AND LotRef <> '' AND ShipDest <> 'TES' AND LEFT(OrderNo,4) = 'SOAD';

		-- 2. active plan POs
		SELECT DISTINCT RIGHT(PONo, 9) AS PONo9
		INTO #ActivePO9
		FROM dbo.InlineFGPlanLoad WITH(NOLOCK)
		WHERE Comment2 IN ('New','Rev') AND SchExFactory >= DATEADD(DAY,-30,GETDATE()) AND LEFT(InvNo,1) = 'V';

		--#TempA
		SELECT y.PONo, y.CTNSeriNo, y.PlanRefNo 
		INTO #TempA 
		FROM InlineFGsWHPkList y WITH(NOLOCK)
		INNER JOIN #TempA_Filter fy ON y.PONo = fy.LotRef
		WHERE y.SysCreateDate > DATEADD(DAY,-180,GETDATE());
		
		--#TempB
		SELECT p.PONo, p.CTNBarCode, p.CTNSeriNo, p.Factory 
		INTO #TempB 
		FROM InlineFGsWHCTNMaster p WITH(NOLOCK)
		INNER JOIN #TempA_Filter fp ON p.PONo = fp.LotRef
		WHERE ShipStatus IS NULL AND p.ReScan IS NULL;
		
		--#TempC
		SELECT k.PONo, k.Final, k.Comment1, k.Comment2, k.RecNo INTO #TemC FROM
		(
			SELECT p.* ,ROW_NUMBER() OVER(PARTITION BY p.PONo ORDER BY p.RecNo DESC) Rnum FROM 
			(
				SELECT TOP 2000 * FROM InlineFGsWHFinCMT WITH(NOLOCK) ORDER BY RecNo DESC
			) p
		) k
		WHERE Rnum = 1;

		--#TempE_Filter & #TempE
		SELECT DISTINCT CAST(LotRef AS NVARCHAR(50)) AS LotRef
		INTO #TempE_Filter
		FROM dbo.saoship WITH(NOLOCK)
		WHERE CAST(ShipDate AS DATE) >= DATEADD(DAY,-180,GETDATE()) AND LotRef <> '' AND ShipDest <> 'TES' AND LEFT(OrderNo,4) = 'SOAD';

		SELECT DISTINCT a.PONo, a.PlanRefNo AS LogNo, b.RecNo, b.Factory
		INTO #TempE
		FROM InlineFGsWHPkList a WITH(NOLOCK), InlineFGsWHCTNMaster b WITH(NOLOCK), #TempE_Filter fa 
		WHERE b.SysCreateDate > DATEADD(YEAR,-1,GETDATE()) AND b.ShipStatus IS NULL AND a.CTNSeriNo = b.CTNSeriNo AND a.PONo = fa.LotRef;

		--#ttu (Tá»‘i Æ°u dÃ¹ng #ActivePO9 vÃ  PONo_9)
		SELECT 
			t.PONo,
			STUFF((
				SELECT DISTINCT ', ' + b2.CTNLocation
				FROM InlineFGsWHPkList a2 WITH(NOLOCK)
				LEFT JOIN InlineFGsWHCTNMaster b2 WITH(NOLOCK) ON a2.CTNSeriNo = b2.CTNSeriNo
				WHERE LEFT(a2.PONo,2) NOT IN ('46','47','48') AND b2.ShipStatus IS NULL AND a2.PONo = t.PONo
				FOR XML PATH(''), TYPE
			).value('.', 'NVARCHAR(MAX)'), 1, 1, '') AS CTNLocation,
			SUM(t.Qty) AS TotalQty
		INTO #ttu
		FROM (
			SELECT 
				a.PONo,
				b.CTNLocation,
				COUNT(b.CTNSeriNo) AS Qty
			FROM InlineFGsWHPkList a WITH(NOLOCK)
			INNER JOIN #ActivePO9 p ON a.PONo_9 = p.PONo9
			LEFT JOIN InlineFGsWHCTNMaster b WITH(NOLOCK) ON a.CTNSeriNo = b.CTNSeriNo 
			WHERE LEFT(a.PONo,2) NOT IN ('46','47','48') AND b.ShipStatus IS NULL
			GROUP BY a.PONo, b.CTNLocation, a.CTNL, a.CTNW, CTNH
		) t
		GROUP BY t.PONo;

		SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.Comment1 Final,b.CTNLocation POLocation,a.Comment2,a.LogNo
		INTO #TempH 
		FROM InlineFGPlanLoad a WITH(NOLOCK)
		LEFT JOIN #ttu b ON RIGHT(a.PONo,9) = RIGHT(b.PONo,9)
		WHERE a.Comment2 IN ('New','Rev') AND a.SchExFactory >= DATEADD(DAY,-30,GETDATE()) AND LEFT(a.InvNo,1) = 'V'
		GROUP BY a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.Comment1,b.CTNLocation,a.Comment2,a.LogNo;

		DROP TABLE #ttu, #ActivePO9;
		
		--#TempHx
		SELECT a.* ,ROW_NUMBER() OVER(PARTITION BY a.PONo,a.PkListRef ORDER BY a.RecNo DESC) Rnum 
		INTO #TempHx 
		FROM InlineFGsWHFinInsHis a WITH(NOLOCK)
		WHERE SysCreateDate > DATEADD(DAY,-180,GETDATE());
		
		--#TempZ
		SELECT x.PONo, COUNT(x.CTNBarCode) InCTNQty, x.PlanRefNo, x.Factory 
		INTO #TempZ 
		FROM 
			(
				SELECT DISTINCT CASE WHEN n.PONo IS NULL THEN m.PONo ELSE n.PONo END PONo, m.CTNBarCode, n.PlanRefNo, m.Factory 
				FROM #TempA n
				INNER JOIN #TempB m ON m.CTNSeriNo = n.CTNSeriNo
			) x
		GROUP BY x.PONo, x.PlanRefNo, x.Factory;

		--#Temp
		SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty , b.InCTNQty, CONVERT(DECIMAL(6,2),b.InCTNQty*100/a.CTNQty) PerClose, a.Final, a.POLocation,a.Comment2,a.LogNo,b.Factory 
		INTO #Temp 
		FROM #TempH a 
		LEFT JOIN #TempZ b ON a.PONo = b.PONo AND a.LogNo = b.PlanRefNo
		UNION
		SELECT * FROM InlineFGsManualLoad WITH(NOLOCK) WHERE StyleNo='' 
		ORDER BY a.SchExFactory DESC;

		--#Base & #TemD (Tá»‘i Æ°u dÃ¹ng t2.PONo_9)
		SELECT DISTINCT t3.PONo, t3.Factory, t1.CTNLocation
		INTO #Base
		FROM InlineFGsWHCTNMaster t1 WITH(NOLOCK)
		INNER JOIN InlineFGsWHPkList t2 WITH(NOLOCK) ON t1.CTNSeriNo = t2.CTNSeriNo
		INNER JOIN #Temp t3 ON t2.PONo_9 = RIGHT(t3.PONo, 9)
		WHERE t1.ShipStatus IS NULL AND t1.CTNLocation IS NOT NULL;

		SELECT b.PONo, b.Factory,
			STUFF((
				SELECT ',' + x.CTNLocation
				FROM #Base x WHERE x.PONo = b.PONo
				FOR XML PATH(''), TYPE
			).value('.', 'NVARCHAR(MAX)'), 1, 1, '') AS CTNLocation
		INTO #TemD FROM #Base b GROUP BY b.PONo, b.Factory;

		UPDATE #Temp SET POLocation = CTNLocation FROM #Temp t4, #TemD t5 WHERE t4.PONo = t5.PONo;
		
		--#TempHy
		SELECT bb.PONo,
		CASE
			WHEN cc.Final = 'F-Ok' THEN 'F-Ok'
			WHEN bb.CTNInsResult IS NOT NULL THEN bb.CTNInsResult
			WHEN cc.Final = 'NR4Ins' THEN 'N.Thug'
			WHEN cc.Final = 'Get' THEN 'L.Finl'
			WHEN bb.MisCTN = 'M' THEN 'M'
			WHEN bb.MisCTN = '*' THEN 'W.Insp'
			ELSE NULL END Final, PkListRef, LotorFull
		INTO #TempHy FROM #TempHx bb
		LEFT JOIN #TemC cc ON cc.PONo = bb.PONo
		WHERE bb.Rnum=1 AND (bb.MisCTN IN ('M','*') OR bb.MisCTN IS NULL);

		SELECT a.LogNo,a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty , a.InCTNQty, a.PerClose, c.Final, a.POLocation,a.Comment2,a.Factory
		INTO #TempF 
		FROM #Temp a LEFT JOIN #TempHy c ON a.PONo = SUBSTRING(c.PONo,LEN(c.PONo) - LEN(a.PONo) + 1,LEN(a.PONo)) AND c.Final IS NOT NULL AND a.LogNo=c.PkListRef;

		SELECT ff.StyleNo,ff.PONo,ff.Country,ff.OrderQty,ff.SchExFactory,ff.Fowarder,ff.InvNo,ff.CTNQty , ff.InCTNQty, ff.PerClose, ff.Final, ff.POLocation,ff.Comment2,ff.Factory 
		INTO #tempTu
		FROM #TempF ff LEFT JOIN #TempE xx ON ff.LogNo = xx.LogNo AND LEFT(ff.PONo,9) = LEFT(xx.PONo,9)
		GROUP BY ff.StyleNo,ff.PONo,ff.Country,ff.OrderQty,ff.SchExFactory,ff.Fowarder,ff.InvNo,ff.CTNQty , ff.InCTNQty, ff.PerClose, ff.Final, ff.POLocation,ff.Comment2,ff.Factory
		ORDER BY ff.SchExFactory DESC;

		-- #Temp_PKList dÃ¹ng b.PONo_9 Ä‘á»ƒ dÃ¹ng Index
		SELECT b.PlanRefNo, b.PONo, b.BuyerItem, b.ModelNo, b.CustSize, b.ManuSize, b.GPSSize, b.CTNNo, b.CTNSeriNo, b.PackedQty, b.SysCreateDate, b.CreatedBy, b.Factory, b.RecNo, b.GrssW, b.NetW, b.InsPickCTN, b.InsGetCTN, b.CTNL, b.CTNW, b.CTNH, b.OrderNo, b.NumberIn
		INTO #Temp_PKList
		FROM #tempTu a
		LEFT JOIN dbo.InlineFGsWHPkList b WITH(NOLOCK) ON RIGHT(a.PONo,9) = b.PONo_9 AND b.SysCreateDate >= @vCurrent_D_3Y
		WHERE b.CTNL IS NOT NULL
		UNION ALL
		SELECT P1.PlanRefNo, P1.PONo, P1.BuyerItem, P1.ModelNo, P1.CustSize, P1.ManuSize, P1.GPSSize, P1.CTNNo, P1.CTNSeriNo, P1.PackedQty, P1.SysCreateDate, P1.CreatedBy, P1.Factory, P1.RecNo, P2.GrssW, P2.NetW, P1.InsPickCTN, P1.InsGetCTN, P2.CTNL, P2.CTNW, P2.CTNH, P1.OrderNo, P1.NumberIn
		FROM
			(
				SELECT b.*
				FROM #tempTu a
				LEFT JOIN dbo.InlineFGsWHPkList b WITH(NOLOCK) ON RIGHT(a.PONo,9) = b.PONo_9 AND b.SysCreateDate >= @vCurrent_D_3Y
			) P1
			INNER JOIN (
				SELECT b.*
				FROM #tempTu a
				LEFT JOIN dbo.InlineFGsWHPkList b WITH(NOLOCK) ON RIGHT(a.PONo,9) = b.PONo_9 AND b.SysCreateDate >= @vCurrent_D_3Y
			) P2 ON P1.PONo = P2.PONo AND P2.CTNSeriNo = P1.CTNSeriNo AND P2.CTNL IS NOT NULL
		WHERE P1.CTNL IS NULL;

		SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,SUM(CAST(b.CTNL AS FLOAT)*CAST(b.CTNH AS FLOAT)*CAST(b.CTNW AS FLOAT)) CBM,CAST(CAST(ISNULL(b.CTNL,'') AS FLOAT) * 1000 AS VARCHAR) + CAST(CAST(ISNULL(b.CTNW,'') AS FLOAT) * 1000 AS VARCHAR) + CAST(CAST(ISNULL(b.CTNH,'') AS FLOAT) * 1000 AS VARCHAR) CTNSize 
		INTO #tempTu1
		FROM #tempTu a
		LEFT JOIN #Temp_PKList b ON a.PONo = b.PONo
		GROUP BY a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,b.CTNL,b.CTNH,b.CTNW;

		SELECT StyleNo,RIGHT(PONo, LEN(PONo) - 1) PONo,Country,OrderQty,SchExFactory,Fowarder,InvNo,CTNQty,InCTNQty,PerClose,Final,POLocation,Comment2,Factory,CTNSize,SUM(CBM) CBM
		INTO #tempp_
		FROM (SELECT DISTINCT a.StyleNo,a.PONo,a.Country,a.OrderQty,CONVERT(VARCHAR(10),a.SchExFactory,120) SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,a.CBM,
		(
			SELECT b.CTNSize + ',' AS [text()]
			FROM #tempTu1 b WHERE a.StyleNo = b.StyleNo AND a.PONo = b.PONo  AND a.Country = b.Country AND a.OrderQty = b.OrderQty AND a.SchExFactory = b.SchExFactory 
			AND a.Fowarder = b.Fowarder AND a.InvNo = b.InvNo AND a.CTNQty = b.CTNQty AND a.InCTNQty = b.InCTNQty AND a.PerClose = b.PerClose AND a.POLocation = b.POLocation AND a.Comment2 = b.Comment2 AND a.Factory = b.Factory
			ORDER BY a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory
			FOR XML PATH('')
		) CTNSize
		FROM #tempTu1 a) a
		GROUP BY StyleNo,RIGHT(PONo, LEN(PONo) - 1),Country,OrderQty,SchExFactory,Fowarder,InvNo,CTNQty,InCTNQty,PerClose,Final,POLocation,Comment2,Factory,CTNSize;

		SELECT DISTINCT PONo_9 AS PONo, CreatedBy
		INTO #Temp_CreatedBy
		FROM dbo.InlineFGsWHCTNMaster WITH(NOLOCK)
		WHERE PONo_9 IN (SELECT DISTINCT PONo FROM #tempp_);

		SELECT DISTINCT a.PONo,
		CreatedBy = STUFF((SELECT ',' + CAST(b.CreatedBy AS NVARCHAR(1000))
					FROM #Temp_CreatedBy b
					WHERE a.PONo = b.PONo
					FOR XML PATH (''))
					, 1, 1, '')
		INTO #Temp_AfterCombine
		FROM #Temp_CreatedBy a;

		SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,a.CTNSize,a.CBM,b.CreatedBy
		INTO #Temp_F1
		FROM #tempp_ a
		LEFT JOIN #Temp_AfterCombine b ON b.PONo = a.PONo;

		-- #Temp_W (Tá»‘i Æ°u filter #ActiveCTN trÆ°á»›c khi ROW_NUMBER())
		SELECT DISTINCT b.CTNBarCode
		INTO #ActiveCTN
		FROM #Temp_F1 a
		INNER JOIN dbo.InlineFGsWHCTNMaster b WITH(NOLOCK) ON a.PONo = b.PONo_9
		WHERE b.ReScan IS NULL;

		;WITH CTE_MaxRecNo AS (
			SELECT w.*,
				   ROW_NUMBER() OVER (PARTITION BY w.CTNBarCode ORDER BY w.RecNo DESC) AS rn
			FROM dbo.InlineFGsWHCTNActWght w WITH(NOLOCK)
			INNER JOIN #ActiveCTN c ON w.CTNBarCode = c.CTNBarCode
		)
		SELECT a.PONo, 
			   SUM(b.ActualWght) AS TotalActualWght,
			   COUNT(DISTINCT a.CTNBarCode) AS TotalCTNBarCode
		INTO #Temp_W
		FROM (
			SELECT DISTINCT b.PONo_9 AS PONo, b.CTNSeriNo, b.CTNBarCode
			FROM #Temp_F1 a
			INNER JOIN dbo.InlineFGsWHCTNMaster b WITH(NOLOCK) ON a.PONo = b.PONo_9
			WHERE b.ReScan IS NULL
		) a
		LEFT JOIN CTE_MaxRecNo b ON a.CTNBarCode = b.CTNBarCode AND b.rn = 1
		GROUP BY a.PONo;

		SELECT a.*, CAST(b.TotalActualWght AS NVARCHAR) + '/' + CAST(b.TotalCTNBarCode AS NVARCHAR) WeightCTN
		FROM #Temp_F1 a
		LEFT JOIN #Temp_W b ON a.PONo = b.PONo;

		DROP TABLE #TempA_Filter, #TempA, #TempB, #TemC, #TempE_Filter, #TempE, #TempH, #TempHx, #TempZ, #Temp, #Base, #TemD, #TempHy, #TempF, #tempTu, #Temp_PKList, #tempTu1, #tempp_, #Temp_CreatedBy, #Temp_AfterCombine, #Temp_F1, #ActiveCTN, #Temp_W;
	END
ELSE IF(@Cust = 'Puma')
	BEGIN
	---------------------------------------- link with SCAN table[0]
	--#TempAA
	SELECT y.PONo,y.CTNSeriNo,y.PlanRefNo
	INTO #TempAA 
	FROM InlineFGsWHPkList y WITH(NOLOCK) WHERE y.SysCreateDate > DATEADD(day,-180,GETDATE()) AND PONo LIKE '4%'
	
	--#TempBB
	SELECT p.PONo, p.CTNBarCode, p.CTNSeriNo,p.Factory 
	INTO #TempBB
	FROM InlineFGsWHCTNMaster p WITH(NOLOCK) WHERE SysCreateDate > DATEADD(day,-180,GETDATE()) AND ShipStatus IS NULL AND PONo LIKE '4%'
	
	--#TempCC
	SELECT k.PONo, k.Final, k.Comment1, k.Comment2, k.RecNo INTO #TemCC FROM
	(
		SELECT p.* ,ROW_NUMBER() OVER(PARTITION BY p.PONo ORDER BY p.RecNo DESC) Rnum FROM 
		(
			SELECT TOP 2000 * FROM InlineFGsWHFinCMT WITH(NOLOCK) WHERE PONo LIKE '4%' ORDER BY RecNo DESC
		) p
	) k
	WHERE Rnum = 1
	
	--#TempEE
	SELECT DISTINCT a.PONo,a.PlanRefNo AS LogNo,b.RecNo,b.Factory
	INTO #TempEE
	FROM InlineFGsWHPkList a WITH(NOLOCK) INNER JOIN InlineFGsWHCTNMaster b WITH(NOLOCK) ON a.CTNSeriNo = b.CTNSeriNo
	WHERE b.SysCreateDate > DATEADD(YEAR,-1,GETDATE()) AND b.ShipStatus IS NULL AND (COALESCE(b.ShipStatus,'') <> 'del' AND COALESCE(b.ShipStatus,'') <> 'Rv') AND a.PONo LIKE '4%'

	SELECT a.PONo,b.CTNLocation,COUNT(b.CTNSeriNo) Qty 
	INTO #ttuU 
	FROM (SELECT * FROM InlineFGsWHPkList WITH(NOLOCK) WHERE PONo LIKE '4%') a
	LEFT JOIN InlineFGsWHCTNMaster b WITH(NOLOCK) ON a.CTNSeriNo = b.CTNSeriNo WHERE b.ShipStatus IS NULL GROUP BY a.PONo,b.CTNLocation,a.CTNL,a.CTNW,CTNH

	SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.Comment1 Final,b.CTNLocation POLocation,a.Comment2,a.LogNo  
	INTO #TempHH 
	FROM (SELECT * FROM InlineFGPlanLoad WITH(NOLOCK) WHERE InvNo LIKE 'THKAOP%') a
	LEFT JOIN #ttuU b ON a.PONo = b.PONo
	WHERE a.Comment2 IN ('New','Rev') AND a.SchExFactory >= DATEADD(day,-14,@MCutOfTime)
	GROUP BY a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.Comment1,b.CTNLocation,a.Comment2,a.LogNo

	DROP TABLE #ttuU
	
	--#TempHxX
	SELECT a.* ,ROW_NUMBER() OVER(PARTITION BY a.PONo,a.PkListRef ORDER BY a.RecNo DESC) Rnum 
	INTO #TempHxX 
	FROM (SELECT * FROM InlineFGsWHFinInsHis WITH(NOLOCK) WHERE SysCreateDate > DATEADD(day,-180,GETDATE()) AND PONo LIKE '4%') a
	
	--#TempZZ
	SELECT x.PONo,COUNT(x.CTNBarCode) InCTNQty, x.PlanRefNo,x.Factory 
	INTO #TempZZ 
	FROM 
		(
			SELECT DISTINCT CASE WHEN n.PONo IS NULL THEN m.PONo ELSE n.PONo END PONo, m.CTNBarCode,n.PlanRefNo,m.Factory FROM 
				#TempAA n
				INNER JOIN #TempBB m ON m.CTNSeriNo = n.CTNSeriNo
		) x
	GROUP BY x.PONo,x.PlanRefNo,x.Factory

	SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty , b.InCTNQty, CONVERT(DECIMAL(6,2),b.InCTNQty*100/a.CTNQty) PerClose, a.Final, a.POLocation,a.Comment2,a.LogNo,b.Factory 
	INTO #TempP 
	FROM #TempHH a LEFT JOIN #TempZZ b ON a.PONo = b.PONo
	UNION
	SELECT * FROM InlineFGsManualLoad WITH(NOLOCK) WHERE StyleNo='' ORDER BY a.SchExFactory DESC

	SELECT CTNLocation,t3.PONo,t3.Factory INTO #TemDD FROM InlineFGsWHCTNMaster t1 WITH(NOLOCK),InlineFGsWHPkList t2 WITH(NOLOCK),#TempP t3 WHERE ShipStatus IS NULL AND CTNLocation IS NOT NULL AND t1.CTNSeriNo= t2.CTNSeriNo AND RIGHT(t2.PONo,LEN(t3.PONo)) = t3.PONo
	
	UPDATE #TempP SET POLocation = CTNLocation FROM #TempP t4, #TemDD t5 WHERE t4.PONo = t5.PONo
	
	SELECT bb.PONo,
	CASE
		WHEN cc.Final = 'F-Ok' THEN 'F-Ok'
		WHEN bb.CTNInsResult IS NOT NULL THEN bb.CTNInsResult
		WHEN cc.Final = 'NR4Ins' THEN 'N.Thug'
		WHEN cc.Final = 'Get' THEN 'L.Finl'
		WHEN bb.MisCTN = 'M' THEN 'M'
		WHEN bb.MisCTN = '*' THEN 'W.Insp'
		ELSE NULL END Final, PkListRef, LotorFull
	INTO #TempHyY 
	FROM #TempHxX bb
	LEFT JOIN #TemCC cc ON cc.PONo = bb.PONo
	WHERE bb.Rnum=1 AND (bb.MisCTN IN ('M','*') OR bb.MisCTN IS NULL)

	SELECT a.LogNo,a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty , a.InCTNQty, a.PerClose, c.Final, a.POLocation,a.Comment2,a.Factory
	INTO #TempFF FROM 
		#TempP a 
		LEFT JOIN #TempHyY c ON a.PONo = SUBSTRING(c.PONo,LEN(c.PONo) - LEN(a.PONo) + 1,LEN(a.PONo)) AND c.Final IS NOT NULL AND a.LogNo=c.PkListRef

	SELECT ff.StyleNo,ff.PONo,ff.Country,ff.OrderQty,ff.SchExFactory,ff.Fowarder,ff.InvNo,ff.CTNQty , ff.InCTNQty, ff.PerClose, ff.Final, ff.POLocation,ff.Comment2,ff.Factory 
	INTO #tempTuU
	FROM
	#TempFF ff LEFT JOIN #TempEE xx ON ff.LogNo = xx.LogNo AND ff.PONo = SUBSTRING(xx.PONo,LEN(xx.PONo) - LEN(ff.PONo) + 1,LEN(ff.PONo))
	WHERE xx.LogNo IS NULL
	GROUP BY ff.StyleNo,ff.PONo,ff.Country,ff.OrderQty,ff.SchExFactory,ff.Fowarder,ff.InvNo,ff.CTNQty , ff.InCTNQty, ff.PerClose, ff.Final, ff.POLocation,ff.Comment2,ff.Factory
	ORDER BY ff.SchExFactory DESC

	DROP TABLE #TempZZ,#TempP,#TempAA,#TempBB,#TemDD,#TempHH,#TempHxX,#TempHyY,#TemCC,#TempEE,#TempFF

	SELECT a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,SUM(CAST(b.CTNL AS FLOAT)*CAST(b.CTNH AS FLOAT)*CAST(b.CTNW AS FLOAT)) CBM,CAST(CAST(b.CTNL AS FLOAT) * 1000 AS VARCHAR) + CAST(CAST(b.CTNW AS FLOAT) * 1000 AS VARCHAR) + CAST(CAST(b.CTNH AS FLOAT) * 1000 AS VARCHAR) CTNSize 
	INTO #tempTu11
	FROM #tempTuU a
	LEFT JOIN InlineFGsWHPkList b WITH(NOLOCK) ON a.PONo = b.PONo
	GROUP BY a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,b.CTNL,b.CTNH,b.CTNW

	SELECT DISTINCT a.StyleNo,a.PONo,a.Country,a.OrderQty,CONVERT(DATE,a.SchExFactory) SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory,a.CBM,
	(
		SELECT b.CTNSize + ',' AS [text()]
		FROM #tempTu11 b WHERE a.StyleNo = b.StyleNo AND a.PONo = b.PONo AND a.Country = b.Country AND a.OrderQty = b.OrderQty AND a.SchExFactory = b.SchExFactory 
		AND a.Fowarder = b.Fowarder AND a.InvNo = b.InvNo AND a.CTNQty = b.CTNQty AND a.InCTNQty = b.InCTNQty AND a.PerClose = b.PerClose AND a.POLocation = b.POLocation AND a.Comment2 = b.Comment2 AND a.Factory = b.Factory
		ORDER BY a.StyleNo,a.PONo,a.Country,a.OrderQty,a.SchExFactory,a.Fowarder,a.InvNo,a.CTNQty,a.InCTNQty,a.PerClose,a.Final,a.POLocation,a.Comment2,a.Factory
		FOR XML PATH('')
	) CTNSize
	FROM #tempTu11 a

	DROP TABLE #tempTuU,#tempTu11
	END
END
