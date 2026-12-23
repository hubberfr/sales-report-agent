package org.example.salesreportagent.report;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.report.model.PreparedReport;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** 会话内的报表接口：预览数据、发布版本、查询来源、下载离线 HTML。 */
@RestController
@RequestMapping("/api/sessions/{sessionId}/reports")
@RequiredArgsConstructor
public class ReportController {
    private final ReportPreparationService preparation;
    private final ReportArchiveService archives;
    private final ReportService reports;

    /** 只计算和核对，不写版本、不生成文件。 */
    @PostMapping("/prepare")
    public PreparedReport prepare(@PathVariable long sessionId, @RequestBody MonthlyRequest request) {
        return preparation.monthly(sessionId, request);
    }

    /** 生成离线 HTML，核验通过后发布为一个新版本。 */
    @PostMapping
    public ReportService.Published publish(@PathVariable long sessionId,
                                           @RequestBody MonthlyRequest request) {
        return reports.publishMonthly(sessionId, request);
    }

    @GetMapping
    public List<ReportArchiveService.Version> versions(@PathVariable long sessionId) {
        return archives.versions(sessionId);
    }

    @GetMapping("/{version}")
    public PreparedReport load(@PathVariable long sessionId, @PathVariable int version) {
        return archives.load(sessionId, version);
    }

    @GetMapping("/{version}/cells/{key}")
    public ReportCell source(@PathVariable long sessionId, @PathVariable int version,
                             @PathVariable String key) {
        return archives.findCell(sessionId, version, key);
    }

    @GetMapping(value = "/{version}/artifact", produces = "text/html;charset=UTF-8")
    public ResponseEntity<byte[]> artifact(@PathVariable long sessionId, @PathVariable int version,
                                           @RequestParam(defaultValue = "false") boolean download) {
        byte[] html = archives.loadHtml(sessionId, version);
        ContentDisposition disposition = (download ? ContentDisposition.attachment()
                : ContentDisposition.inline())
                .filename("report-" + sessionId + "-v" + version + ".html")
                .build();
        return ResponseEntity.ok()
                .contentType(new MediaType("text", "html", StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(html);
    }
}
