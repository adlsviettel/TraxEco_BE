package com.trax.eco.dto.response;

import lombok.Builder;
import lombok.Data;
import java.util.List;

@Data
@Builder
public class TccAnalyticsResponse {
    private int totalInput;
    private int totalOutput;
    private int inProcess;
    private int notStarted;
    private double completionRate;
    private double avgWorkingDays;
    private int totalDelivery;
    
    private List<ChartData> byMonth;
    private List<CustomerChartData> byCustomer;
    private List<StatusChartData> byStatus;

    @Data
    @Builder
    public static class ChartData {
        private String month;
        private int count;
    }

    @Data
    @Builder
    public static class CustomerChartData {
        private String customer;
        private int count;
    }

    @Data
    @Builder
    public static class StatusChartData {
        private String status;
        private int count;
    }
}
