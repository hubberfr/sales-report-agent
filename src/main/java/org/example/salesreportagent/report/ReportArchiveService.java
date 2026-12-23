package org.example.salesreportagent.report;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.common.LocalFileStore;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.report.model.PreparedReport;
import org.example.salesreportagent.session.SessionService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.example.salesreportagent.report.persistence.ReportMapper;
import org.example.salesreportagent.report.persistence.ReportEntity;
import org.example.salesreportagent.domain.ReportSpec;
import java.util.Map;
import java.time.YearMonth;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.example.salesreportagent.common.LocalFileStore.Kind.REPORT;

@Service
@RequiredArgsConstructor
public class ReportArchiveService {
    private final ReportMapper mapper;
    private final SessionService sessions;
    private final LocalFileStore files;
    private final ObjectMapper json;

    private record Plan(YearMonth month, Map<ReportSpec.Dimension, String> filters, ReportSpec spec,
                        boolean coverageConfirmed) {}
    private record Result(List<String> summaryKeys, List<PreparedReport.Day> trend,
                          List<PreparedReport.Group> groups, Map<String, ReportCell> cells) {}

    public record Version(int version, String template, LocalDateTime createdAt) {}

    public List<Version> versions(long sessionId) {
        sessions.requireSession(sessionId);
        return mapper.listVersions(sessionId).stream()
                .map(row -> new Version(row.getVersion(), row.getTemplateType(), row.getCreatedAt())).toList();
    }

    /** 仅由内部报表流程在成品检查通过后调用，没有接收客户端 HTML 或核验标志的写接口。 */
    @Transactional
    int publish(long sessionId, PreparedReport data, String html) {
        if (html == null || html.isBlank()) throw new IllegalArgumentException("缺少核验产物");
        // 同一事务先更新会话行，串行分配该任务的下一个版本。唯一索引和复合外键仍保留。
        sessions.touch(sessionId);
        var existing = mapper.listVersions(sessionId);
        int version = existing.isEmpty() ? 1 : existing.getFirst().getVersion() + 1;
        var row = new ReportEntity();
        row.setSessionId(sessionId);
        row.setDatasetId(data.datasetId());
        row.setVersion(version);
        row.setTemplateType(data.spec().template().name());
        row.setPlanJson(json.writeValueAsString(
                new Plan(data.month(), data.filters(), data.spec(), data.coverageConfirmed())));
        row.setResultJson(json.writeValueAsString(
                new Result(data.summaryKeys(), data.trend(), data.groups(), data.cells())));
        row.setVerifyStatus(true);
        row.setFilePath(files.save(REPORT, sessionId, html.getBytes(StandardCharsets.UTF_8)));
        mapper.insert(row);
        return version;
    }

    public PreparedReport load(long sessionId, int version) {
        var row = requireVersion(sessionId, version);
        var plan = json.readValue(row.getPlanJson(), Plan.class);
        var result = json.readValue(row.getResultJson(), Result.class);
        return new PreparedReport(row.getDatasetId(), plan.month(), plan.filters(), plan.spec(),
                plan.coverageConfirmed(), result.summaryKeys(), result.trend(), result.groups(), result.cells());
    }

    public ReportCell findCell(long sessionId, int version, String key) {
        var cell = load(sessionId, version).cells().get(key);
        if (cell == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该版本不存在指定指标");
        return cell;
    }

    public byte[] loadHtml(long sessionId, int version) {
        var row = requireVersion(sessionId, version);
        return files.read(REPORT, sessionId, Path.of(row.getFilePath()));
    }

    private ReportEntity requireVersion(long sessionId, int version) {
        var row = mapper.find(sessionId, version);
        if (row == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "该任务没有此已核验版本");
        return row;
    }
}
