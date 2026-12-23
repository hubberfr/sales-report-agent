package org.example.salesreportagent.domain;

import java.time.LocalDate;
import java.util.Map;

/**
 * 服务端根据当前会话和选中的历史版本组装。首次生成时 baseVersion 和 previousSpec 为空。
 * 引用对应的真实月份、渠道等仅用于本地计算，不把整个对象交给模型。
 */
public record ReportContext(
        DatasetSnapshot snapshot,
        Integer baseVersion,
        ReportSpec previousSpec,
        Map<String, Period> periods,
        Map<String, FilterValue> filterValues,
        boolean coverageConfirmed
) {
    public ReportContext {
        periods = Map.copyOf(periods);
        filterValues = Map.copyOf(filterValues);
    }

    /** 旧的五参数构造方式默认未确认日期覆盖。 */
    public ReportContext(DatasetSnapshot snapshot, Integer baseVersion, ReportSpec previousSpec,
                         Map<String, Period> periods, Map<String, FilterValue> filterValues) {
        this(snapshot, baseVersion, previousSpec, periods, filterValues, false);
    }

    public record Period(LocalDate start, LocalDate end) {}
    public record FilterValue(ReportSpec.Dimension dimension, String value) {}
}
