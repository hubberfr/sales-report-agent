package org.example.salesreportagent.domain;

import java.util.List;
import java.util.Map;

/**
 * 表单和对话共用的报表方案。模型只能选择指标和展示方式。
 * periodRef 和 filters 中的值均为服务端提供的引用，不能指定金额、SQL 或自由公式。
 */
public record ReportSpec(
        Template template,
        String periodRef,
        Map<Dimension, String> filters,
        List<Metric> metrics,
        Dimension groupBy,
        List<Section> sections,
        Chart chart,
        Integer topN
) {
    public ReportSpec {
        filters = filters == null ? Map.of() : Map.copyOf(filters);
        metrics = List.copyOf(metrics);
        sections = List.copyOf(sections);
    }

    public enum Template { WEEKLY, MONTHLY, ANALYSIS }
    public enum Dimension { REGION, CATEGORY, CHANNEL }
    public enum Metric {
        VALID_SALES, ORDER_COUNT, AVG_ORDER, REFUND_ORDER_RATE, REFUND_COUNT, REFUND_BASE_COUNT,
        MOM, YOY, SHARE, SALES_DELTA
    }
    public enum Section { SUMMARY, METRICS, TREND, BREAKDOWN, RANKING, CHANGES, SOURCES }
    public enum Chart { LINE, BAR, NONE }
}
