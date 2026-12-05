package com.trax.eco.payload.request;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class PackingListBulkInsertRequest {

    @JsonAlias({"Factory", "fac", "factoryCode"})
    private String factory;

    @JsonAlias({"CreatedBy", "created_by", "user"})
    private String createdBy;

    @JsonAlias({"Items", "rolls", "data", "list"})
    private List<PackingListRollItem> items;
}
