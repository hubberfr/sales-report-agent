package org.example.salesreportagent.service;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;

import java.util.Map;

/** 两项检查都通过才可交付。核验程序异常时同样不能发布。 */
public interface ReportVerifier {

    /** 第二关。按位置核对正文、表格和图表中的引用，拒绝未登记数字、错绑和漏项。 */
    boolean matchesOutput(ReportSpec spec, Map<String, ReportCell> cells, String html, boolean tableOnly);

    /** 第三关。重读快照，独立复算每个结果，不能复用 MetricService 的聚合逻辑。 */
    boolean matchesSnapshot(ReportContext context, ReportSpec spec, Map<String, ReportCell> cells);
}
