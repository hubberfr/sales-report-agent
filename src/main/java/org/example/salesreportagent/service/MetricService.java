package org.example.salesreportagent.service;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;

import java.util.Map;

/**
 * 按 sales-v1 口径从快照计算，键为稳定的数字标识。金额用 BigDecimal。
 * 有效成交只计 paid 和 shipped。缺少对比期或分母为零时不得补一个虚构的增长率。
 */
public interface MetricService {

    Map<String, ReportCell> calculate(ReportContext context, ReportSpec spec);
}
