package org.example.salesreportagent.service;

import org.example.salesreportagent.agent.ReportPlanner;
import org.example.salesreportagent.agent.ReportTools;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.repository.ReportRepository;

import java.util.HashSet;
import java.util.Map;

/**
 * 报表主流程。各组件实现后再注册为 Spring Bean。
 * 两个入口共用计算与核验，模型没有发布权限。
 */
public final class ReportService {

    private final ReportPlanner planner;
    private final SpecValidator validator;
    private final MetricService metrics;
    private final ReportRenderer renderer;
    private final ReportVerifier verifier;
    private final ReportRepository reports;

    public ReportService(ReportPlanner planner, SpecValidator validator, MetricService metrics,
                         ReportRenderer renderer, ReportVerifier verifier, ReportRepository reports) {
        this.planner = planner;
        this.validator = validator;
        this.metrics = metrics;
        this.renderer = renderer;
        this.verifier = verifier;
        this.reports = reports;
    }

    /** 服务端判断模型是否可用。开发期也可用已确定的表单方案单独联调 HTML 链路。 */
    public Result fromForm(ReportContext context, ReportSpec spec, boolean modelAvailable) {
        return generate(context, spec, !modelAvailable);
    }

    /**
     * 只接收本地去掉具体取值后的指令。confirmedFallback 只可来自已确认的本轮条件，
     * 条件不全时传 null，不能直接沿用上一次的筛选。
     */
    public Result fromChat(ReportContext context, String sanitizedIntent, ReportTools tools,
                           ReportSpec confirmedFallback) {
        var refs = new HashSet<>(context.periods().keySet());
        refs.addAll(context.filterValues().keySet());
        var input = new ReportPlanner.Input(sanitizedIntent, context.previousSpec(), refs);

        return switch (planner.plan(input, tools)) {
            case ReportPlanner.Ready ready -> generate(context, ready.spec(), false);
            case ReportPlanner.Clarify question -> new NeedsInput(question.slot());
            case ReportPlanner.Refuse ignored -> new Rejected(Reason.UNSUPPORTED_REQUEST);
            case ReportPlanner.Unavailable ignored -> confirmedFallback == null
                    ? new NeedsInput("form")
                    : generate(context, confirmedFallback, true);
        };
    }

    private Result generate(ReportContext context, ReportSpec spec, boolean tableOnly) {
        if (!validator.isValid(context, spec)) {
            return new Rejected(Reason.INVALID_PLAN);
        }

        Map<String, ReportCell> cells = Map.copyOf(metrics.calculate(context, spec));
        if (cells.isEmpty()) {
            return new Rejected(Reason.NO_DATA);
        }

        String html = tableOnly ? renderer.renderTable(cells) : renderer.renderHtml(spec, cells);
        if (html == null || html.isBlank() || !verifier.matchesOutput(spec, cells, html, tableOnly)) {
            return new Rejected(Reason.INVALID_OUTPUT);
        }
        if (!verifier.matchesSnapshot(context, spec, cells)) {
            return new Rejected(Reason.SOURCE_MISMATCH);
        }

        // 降级表不占正常报表的版本号。
        if (tableOnly) {
            return new TableOnly(html);
        }
        return new Published(reports.publish(context, spec, cells, html));
    }

    public sealed interface Result {}
    public record Published(int version) implements Result {}
    public record TableOnly(String html) implements Result {}
    public record NeedsInput(String slot) implements Result {}
    public record Rejected(Reason reason) implements Result {}
    public enum Reason { UNSUPPORTED_REQUEST, INVALID_PLAN, NO_DATA, INVALID_OUTPUT, SOURCE_MISMATCH }
}
