package org.example.salesreportagent.report;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.report.model.PreparedReport;
import org.example.salesreportagent.report.render.ReportRenderer;
import org.example.salesreportagent.report.validation.ReportOutputVerifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** 报表发布：准备数据 → 渲染离线页面 → 成品核验 → 归档版本。核验未通过绝不落库。 */
@Service
@RequiredArgsConstructor
public class ReportService {
    private final ReportPreparationService preparation;
    private final ReportRenderer renderer;
    private final ReportOutputVerifier outputVerifier;
    private final ReportArchiveService archive;

    public Published publishMonthly(long sessionId, MonthlyRequest request) {
        return publish(sessionId, preparation.monthly(sessionId, request));
    }

    public Published publish(long sessionId, PreparedReport data) {
        String html = renderer.renderHtml(data);
        List<String> problems = outputVerifier.verify(data, html, false);
        if (!problems.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.valueOf(422),
                    "报表成品核验未通过，未发布：" + String.join("；", problems.stream().limit(5).toList()));
        }
        return new Published(archive.publish(sessionId, data, html));
    }

    public record Published(int version) {
    }
}
