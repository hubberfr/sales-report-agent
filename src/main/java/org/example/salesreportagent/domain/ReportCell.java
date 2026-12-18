package org.example.salesreportagent.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * 一个可核对的业务数字。正文、表格和图表按同一标识引用，随报告保存到 result_json。
 * 派生项通过 inputKeys 关联原值，例如环比关联本月、上月两项成交额。
 */
public record ReportCell(
        ReportSpec.Metric metric,
        BigDecimal value,
        String unit,
        Source source,
        List<String> inputKeys
) {
    public ReportCell {
        inputKeys = List.copyOf(inputKeys);
    }

    public record Source(long datasetId, List<String> fields, LocalDate start, LocalDate end,
                         Map<String, String> conditions, String rule, int rowCount) {
        public Source {
            fields = List.copyOf(fields);
            conditions = Map.copyOf(conditions);
        }
    }
}
