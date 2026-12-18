package org.example.salesreportagent.repository;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;

import java.util.Map;

/** 对应 report 表。读取和发布均限定在服务端确认的会话内。 */
public interface ReportRepository {

    /** 写入已核验产物并追加版本，返回会话内新版本号。把实际期间和筛选条件随方案保存。 */
    int publish(ReportContext context, ReportSpec spec, Map<String, ReportCell> cells, String html);

    ReportSpec loadSpec(long sessionId, int version);

    ReportCell findCell(long sessionId, int version, String key);

    String loadHtml(long sessionId, int version);
}
