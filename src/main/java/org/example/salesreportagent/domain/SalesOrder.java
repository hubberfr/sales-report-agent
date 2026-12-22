package org.example.salesreportagent.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 快照只保留标准列和原 CSV 逻辑记录号，表头为第 1 条。 */
public record SalesOrder(long recordNumber, String orderId, LocalDate orderDate, BigDecimal amount,
                         Status status, String region, String category, String channel) {
    public enum Status { PAID, SHIPPED, REFUNDED, CANCELLED }

    public boolean isSale() {
        return status == Status.PAID || status == Status.SHIPPED;
    }

    public String dimension(ReportSpec.Dimension dimension) {
        return switch (dimension) {
            case CATEGORY -> category;
            case REGION -> region;
            case CHANNEL -> channel;
        };
    }
}
