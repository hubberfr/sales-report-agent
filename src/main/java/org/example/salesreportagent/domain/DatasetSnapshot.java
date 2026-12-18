package org.example.salesreportagent.domain;

import java.nio.file.Path;
import java.util.List;

/** 用户确认映射后冻结的订单快照。文件路径、订单行数和取值只留在服务端。 */
public record DatasetSnapshot(long id, long sessionId, Path filePath, List<Column> columns) {

    public DatasetSnapshot {
        columns = List.copyOf(columns);
    }

    /** 只允许使用标准字段名，不能直接传入用户上传的原始表头和样例值。 */
    public record Column(String code, String type, Role role) {}

    public enum Role { ID, TIME, DIMENSION, MEASURE, STATUS }
}
