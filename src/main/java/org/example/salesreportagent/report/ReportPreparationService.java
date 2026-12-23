package org.example.salesreportagent.report;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.dataset.DatasetService;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.metric.MetricService;
import org.example.salesreportagent.report.model.PreparedReport;
import org.example.salesreportagent.report.validation.SnapshotVerifier;
import org.example.salesreportagent.report.validation.SpecValidator;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.example.salesreportagent.domain.ReportSpec.Metric.AVG_ORDER;
import static org.example.salesreportagent.domain.ReportSpec.Metric.MOM;
import static org.example.salesreportagent.domain.ReportSpec.Metric.ORDER_COUNT;
import static org.example.salesreportagent.domain.ReportSpec.Metric.REFUND_ORDER_RATE;
import static org.example.salesreportagent.domain.ReportSpec.Metric.SHARE;
import static org.example.salesreportagent.domain.ReportSpec.Metric.VALID_SALES;
import static org.example.salesreportagent.domain.ReportSpec.Metric.YOY;
import static org.example.salesreportagent.domain.ReportSpec.Section.BREAKDOWN;
import static org.example.salesreportagent.domain.ReportSpec.Section.METRICS;
import static org.example.salesreportagent.domain.ReportSpec.Section.SOURCES;
import static org.example.salesreportagent.domain.ReportSpec.Section.SUMMARY;
import static org.example.salesreportagent.domain.ReportSpec.Section.TREND;

/** 表单与将来的智能体共享这条数据准备路径：校验、计算、独立复核，不生成文件或版本。 */
@Service
@RequiredArgsConstructor
public class ReportPreparationService {
    private final DatasetService datasets;
    private final SpecValidator validator;
    private final MetricService metrics;
    private final SnapshotVerifier verifier;

    public PreparedReport monthly(long sessionId, MonthlyRequest request) {
        if (request == null) {
            throw badRequest("请提供月报参数");
        }
        var month = request.month();
        if (month == null || month.getYear() < 1 || month.getYear() > 9999) {
            throw badRequest("请提供有效月份，例如 2026-11");
        }
        var snapshot = datasets.load(sessionId);
        var refs = new EnumMap<Dimension, String>(Dimension.class);
        var values = new HashMap<String, ReportContext.FilterValue>();
        for (var dim : Dimension.values()) {
            String value = switch (dim) {
                case CHANNEL -> request.channel();
                case REGION -> request.region();
                case CATEGORY -> request.category();
            };
            if (value == null) {
                continue;
            }
            String ref = "F" + values.size();
            refs.put(dim, ref);
            values.put(ref, new ReportContext.FilterValue(dim, value.strip()));
        }
        var dates = new ReportContext.Period(month.atDay(1), month.atEndOfMonth());
        var context = new ReportContext(snapshot, null, null, Map.of("P", dates), values,
                Boolean.TRUE.equals(request.coverageConfirmed()));
        var group = request.groupBy();
        if (group == null && snapshot.columns().stream().anyMatch(c -> c.code().equals("category"))) {
            group = Dimension.CATEGORY;
        }
        var indicators = new ArrayList<>(List.of(VALID_SALES, ORDER_COUNT, AVG_ORDER, REFUND_ORDER_RATE, MOM, YOY));
        var sections = new ArrayList<>(List.of(SUMMARY, METRICS, TREND));
        if (group != null) {
            sections.add(BREAKDOWN);
            indicators.add(SHARE);
        }
        sections.add(SOURCES);
        var spec = new ReportSpec(ReportSpec.Template.MONTHLY, "P", refs, indicators, group, sections,
                request.chart() == null ? ReportSpec.Chart.LINE : request.chart(), null);
        return prepare(context, spec);
    }

    public PreparedReport prepare(ReportContext context, ReportSpec spec) {
        if (!validator.isValid(context, spec)) {
            throw unprocessable("月报方案或筛选字段无效");
        }
        var cells = metrics.calculate(context, spec);
        if (cells.isEmpty()) {
            throw unprocessable("所选月份和条件下无记录，请调整筛选");
        }
        if (!verifier.matchesSnapshot(context, spec, cells)) {
            throw unprocessable("快照独立复算未通过，已拦截本次月报");
        }

        var month = YearMonth.from(context.periods().get(spec.periodRef()).start());
        var filters = new EnumMap<Dimension, String>(Dimension.class);
        spec.filters().forEach((dim, ref) -> filters.put(dim, context.filterValues().get(ref).value()));
        var trend = new ArrayList<PreparedReport.Day>();
        var groups = new ArrayList<PreparedReport.Group>();
        String dimension = spec.groupBy() == null ? "" : spec.groupBy().name().toLowerCase(Locale.ROOT);
        cells.forEach((key, cell) -> {
            if (key.startsWith("daily.")) {
                trend.add(new PreparedReport.Day(cell.source().start(), key));
            }
            if (cell.metric() == SHARE) {
                groups.add(new PreparedReport.Group(
                        cell.source().conditions().get(dimension),
                        cell.inputKeys().getFirst(), key));
            }
        });
        trend.sort(Comparator.comparing(PreparedReport.Day::date));
        groups.sort(Comparator.comparing((PreparedReport.Group group) -> cells.get(group.salesKey()).value())
                .reversed().thenComparing(PreparedReport.Group::label));
        return new PreparedReport(context.snapshot().id(), month, filters, spec, context.coverageConfirmed(),
                List.of("sales", "orders", "avgOrder", "refundRate", "mom", "yoy"), trend, groups, cells);
    }

    private static ResponseStatusException badRequest(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private static ResponseStatusException unprocessable(String message) {
        return new ResponseStatusException(HttpStatus.valueOf(422), message);
    }
}
