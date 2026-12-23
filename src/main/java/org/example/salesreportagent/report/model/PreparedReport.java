package org.example.salesreportagent.report.model;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec;

import java.time.YearMonth;
import java.util.List;
import java.util.Map;

/**
 * 已与快照核对的月报数据。摘要、趋势、分组只引用 cells，渲染器无需拆键名或二次计算。
 * 这里不包含订单、文件路径、报表版本或成品核验标志。
 */
public record PreparedReport(
        long datasetId,
        YearMonth month,
        Map<ReportSpec.Dimension, String> filters,
        ReportSpec spec,
        boolean coverageConfirmed,
        List<String> summaryKeys,
        List<Day> trend,
        List<Group> groups,
        Map<String, ReportCell> cells
) {
    public PreparedReport {
        filters = Map.copyOf(filters);
        summaryKeys = List.copyOf(summaryKeys);
        trend = List.copyOf(trend);
        groups = List.copyOf(groups);
        cells = Map.copyOf(cells);
    }

    public record Day(java.time.LocalDate date, String salesKey) {}
    public record Group(String label, String salesKey, String shareKey) {}
}
