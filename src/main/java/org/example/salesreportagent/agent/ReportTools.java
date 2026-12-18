package org.example.salesreportagent.agent;

import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportSpec;

import java.util.List;

/**
 * 每轮由服务端绑定当前任务。后续只将这三个操作暴露给模型。
 * 查询工具不返回订单、真实枚举值或聚合结果。提交只反馈状态，计算与发布交给 ReportService。
 */
public interface ReportTools {

    List<DatasetSnapshot.Column> inspectSchema();

    String lookupMetric(ReportSpec.Metric metric);

    PlanStatus submitPlan(ReportSpec spec);

    enum PlanStatus { ACCEPTED, NEEDS_CLARIFICATION, INVALID }
}
