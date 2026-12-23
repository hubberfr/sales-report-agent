package org.example.salesreportagent.metric;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.dataset.DatasetService;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.EnumMap;

@RestController
@RequestMapping("/api/sessions/{sessionId}")
@RequiredArgsConstructor
public class MetricController {
    private final DatasetService datasets;
    private final MetricService metrics;

    /** 供本地表单核对指标及来源，不发布报告，也不把结果传入模型。 */
    @GetMapping("/metrics/monthly")
    public MetricService.MonthlyPreview monthly(@PathVariable long sessionId, @RequestParam String month,
            @RequestParam(required = false) String channel, @RequestParam(required = false) String category,
            @RequestParam(required = false) String region,
            @RequestParam(defaultValue = "false") boolean coverageConfirmed) {
        YearMonth period;
        try {
            period = YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份应为 yyyy-MM，例如 2026-11");
        }
        var filters = new EnumMap<Dimension, String>(Dimension.class);
        if (channel != null) filters.put(Dimension.CHANNEL, channel.strip());
        if (category != null) filters.put(Dimension.CATEGORY, category.strip());
        if (region != null) filters.put(Dimension.REGION, region.strip());
        var result = metrics.preview(datasets.load(sessionId), period, filters, coverageConfirmed);
        if (result.cells().isEmpty()) {
            throw new ResponseStatusException(HttpStatus.valueOf(422), "所选月份和筛选条件下无记录，请调整筛选");
        }
        return result;
    }
}
