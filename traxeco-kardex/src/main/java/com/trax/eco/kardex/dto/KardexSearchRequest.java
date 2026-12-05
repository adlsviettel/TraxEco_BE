package com.trax.eco.kardex.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * Request body cho /api/kardex/inbound và /api/kardex/pick
 * (usp_Report_Overview_Inbound / usp_Report_Overview_Pick).
 * @pJSONDataSearch gồm: FactoryCode, MachineCode, FromDate, ToDate.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class KardexSearchRequest {

    @Schema(description = "Mã nhà máy (tùy chọn, vd: A1AF1, A1AF2)", example = "A1AF1")
    @JsonAlias({"FactoryCode", "factory_code"})
    private String factoryCode;

    @Schema(description = "Mã máy Kardex (tùy chọn, vd: F1_004)", example = "")
    @JsonAlias({"MachineCode", "machine_code"})
    private String machineCode;

    @Schema(description = "Từ ngày YYYY-MM-DD (bắt buộc cho Inbound & Pick)", example = "2026-11-10")
    @JsonAlias({"FromDate", "from_date"})
    private String fromDate;

    @Schema(description = "Đến ngày YYYY-MM-DD (bắt buộc cho Inbound & Pick)", example = "2026-11-15")
    @JsonAlias({"ToDate", "to_date"})
    private String toDate;

    @Schema(description = "Tùy chọn: truyền thẳng mảng SearchField/SearchValues theo format gốc SP", hidden = true)
    @JsonAlias({"JSONDataSearch", "pJSONDataSearch", "dataSearch", "json_data_search"})
    private Object jsonDataSearch;

    @Schema(description = "Từ khóa tìm kiếm tự do (Barcode, JobNo, ComboCode, PONo)", example = "")
    @JsonAlias({"SearchText", "pSearchText", "search", "search_text"})
    private String searchText = "";

    @Schema(description = "Số trang bắt đầu từ 0 (-1 để lấy toàn bộ)", example = "0")
    @JsonAlias({"PageIndex", "pPageIndex", "page", "page_index"})
    private Integer pageIndex = 0;

    @Schema(description = "Số dòng mỗi trang", example = "20")
    @JsonAlias({"PageSize", "pPageSize", "size", "limit", "page_size"})
    private Integer pageSize = 20;
}
