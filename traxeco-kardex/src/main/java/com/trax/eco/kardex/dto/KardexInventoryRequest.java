package com.trax.eco.kardex.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

/**
 * Request body cho /api/kardex/inventory (usp_Report_Overview_Inventory).
 * @pJSONDataSearch của Inventory chỉ gồm: FactoryCode, MachineCode (không có FromDate/ToDate).
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class KardexInventoryRequest {

    @Schema(description = "Mã nhà máy (tùy chọn, vd: A1AF1, A1AF2)", example = "A1AF2")
    @JsonAlias({"FactoryCode", "factory_code"})
    private String factoryCode;

    @Schema(description = "Mã máy Kardex (tùy chọn, vd: F2_001)", example = "")
    @JsonAlias({"MachineCode", "machine_code"})
    private String machineCode;

    @Schema(description = "Tùy chọn: truyền thẳng mảng SearchField/SearchValues theo format gốc SP", hidden = true)
    @JsonAlias({"JSONDataSearch", "pJSONDataSearch", "dataSearch", "json_data_search"})
    private Object jsonDataSearch;

    @Schema(description = "Từ khóa tìm kiếm tự do (JobNo, ComboCode, PONo)", example = "")
    @JsonAlias({"SearchText", "pSearchText", "search", "search_text"})
    private String searchText = "";

    @Schema(description = "Số trang bắt đầu từ 0 (-1 để lấy toàn bộ)", example = "0")
    @JsonAlias({"PageIndex", "pPageIndex", "page", "page_index"})
    private Integer pageIndex = 0;

    @Schema(description = "Số dòng mỗi trang", example = "20")
    @JsonAlias({"PageSize", "pPageSize", "size", "limit", "page_size"})
    private Integer pageSize = 20;
}
