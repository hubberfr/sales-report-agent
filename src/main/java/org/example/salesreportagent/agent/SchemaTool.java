package org.example.salesreportagent.agent;

import org.example.salesreportagent.domain.DatasetSnapshot;
import org.springframework.ai.tool.annotation.Tool;

import java.util.List;

/** 按当前任务创建。只保留已确认的标准字段，不持有数据快照、原始表头或汇总值。 */
public final class SchemaTool {
    private final List<DatasetSnapshot.Column> columns;

    public SchemaTool(DatasetSnapshot snapshot) {
        this.columns = snapshot.columns();
    }

    @Tool(description = "查询本轮可用的标准订单字段、数据类型和字段角色")
    public List<DatasetSnapshot.Column> inspectSchema() {
        return columns;
    }
}
