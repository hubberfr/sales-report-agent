package org.example.salesreportagent.report;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import org.example.salesreportagent.domain.ReportSpec.Chart;
import org.example.salesreportagent.domain.ReportSpec.Dimension;

import java.time.YearMonth;

/** 表单仅接受月份、筛选和展示选项。不能接收客户端计算的金额、路径或核验标志。 */
public record MonthlyRequest(YearMonth month, String channel, String region, String category,
                             Dimension groupBy, Chart chart, Boolean coverageConfirmed) {

    @JsonAnySetter
    public void rejectUnknown(String name, Object value) {
        throw new IllegalArgumentException("不支持的月报参数：" + name);
    }
}
