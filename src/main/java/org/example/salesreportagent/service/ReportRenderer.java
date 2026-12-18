package org.example.salesreportagent.service;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec;

import java.util.Map;

/** 模板从 cells 按键取值。摘要、表格、图表及来源附录共用同一批数字。 */
public interface ReportRenderer {

    String renderHtml(ReportSpec spec, Map<String, ReportCell> cells);

    /** 模型不可用时只允许表头、数据和来源标记。 */
    String renderTable(Map<String, ReportCell> cells);
}
