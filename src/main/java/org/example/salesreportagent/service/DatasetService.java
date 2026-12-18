package org.example.salesreportagent.service;

import org.example.salesreportagent.domain.DatasetSnapshot;

import java.io.InputStream;
import java.util.List;
import java.util.Map;

/** 任务 06 先实现 CSV，任务 17 再让 Excel 和只读视图复用映射与快照逻辑。 */
public interface DatasetService {

    Preview previewCsv(long sessionId, String fileName, InputStream csv);

    DatasetSnapshot confirm(long sessionId, String uploadId, Map<String, String> mapping);

    DatasetSnapshot load(long sessionId);

    /** 仅供界面确认映射。错误需指出列名或记录号，不得静默跳过错误行。 */
    record Preview(String uploadId, List<String> headers, Map<String, String> suggestedMapping,
                   List<String> issues) {}
}
