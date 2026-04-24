package com.trax.eco.payload.response;

import lombok.Data;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Data
public class PackingPlanResponse {
    private List<Map<String, Object>> packingList = new ArrayList<>(); // Result 1
    private List<Map<String, Object>> packingDetail = new ArrayList<>(); // Result 2
}
