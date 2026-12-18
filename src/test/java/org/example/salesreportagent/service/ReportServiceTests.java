package org.example.salesreportagent.service;

import org.example.salesreportagent.agent.ReportPlanner;
import org.example.salesreportagent.agent.ReportTools;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.repository.ReportRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

/** 只验证编排和阻断条件，不把替身数据当作指标准确率实测。 */
class ReportServiceTests {

    private final ReportPlanner planner = mock(ReportPlanner.class);
    private final ReportTools tools = mock(ReportTools.class);
    private final SpecValidator validator = mock(SpecValidator.class);
    private final MetricService metrics = mock(MetricService.class);
    private final ReportRenderer renderer = mock(ReportRenderer.class);
    private final ReportVerifier verifier = mock(ReportVerifier.class);
    private final ReportRepository reports = mock(ReportRepository.class);
    private final ReportService service = new ReportService(planner, validator, metrics, renderer, verifier, reports);

    private final ReportContext.Period month = new ReportContext.Period(
            LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30));
    private final ReportContext context = new ReportContext(
            new DatasetSnapshot(7, 41, Path.of("orders.csv"), List.of()), null, null,
            Map.of("P", month), Map.of("C", new ReportContext.FilterValue(ReportSpec.Dimension.CHANNEL, "APP")));
    private final ReportSpec spec = new ReportSpec(ReportSpec.Template.MONTHLY, "P",
            Map.of(ReportSpec.Dimension.CHANNEL, "C"), List.of(ReportSpec.Metric.VALID_SALES),
            null, List.of(ReportSpec.Section.SUMMARY), ReportSpec.Chart.NONE, null);
    private final Map<String, ReportCell> cells = Map.of("total", new ReportCell(
            ReportSpec.Metric.VALID_SALES, BigDecimal.TEN, "元", new ReportCell.Source(
            7, List.of("amount"), month.start(), month.end(), Map.of("channel", "APP"), "sales-v1", 1),
            List.of()));

    private void allowCalculation() {
        when(validator.isValid(context, spec)).thenReturn(true);
        when(metrics.calculate(context, spec)).thenReturn(cells);
    }

    @Test
    void chatUsesReferencesAndPublishesOnlyAfterBothChecks() {
        var input = new ReportPlanner.Input("期间 P，渠道 C", null, Set.of("P", "C"));
        when(planner.plan(input, tools)).thenReturn(new ReportPlanner.Ready(spec));
        allowCalculation();
        String html = "<p>成交额 10 元</p>";
        when(renderer.renderHtml(spec, cells)).thenReturn(html);
        when(verifier.matchesOutput(spec, cells, html, false)).thenReturn(true);
        when(verifier.matchesSnapshot(context, spec, cells)).thenReturn(true);
        when(reports.publish(context, spec, cells, html)).thenReturn(1);

        assertEquals(new ReportService.Published(1), service.fromChat(context, input.sanitizedIntent(), tools, null));
        var order = inOrder(validator, metrics, renderer, verifier, reports);
        order.verify(validator).isValid(context, spec);
        order.verify(metrics).calculate(context, spec);
        order.verify(renderer).renderHtml(spec, cells);
        order.verify(verifier).matchesOutput(spec, cells, html, false);
        order.verify(verifier).matchesSnapshot(context, spec, cells);
        order.verify(reports).publish(context, spec, cells, html);
    }

    @Test
    void clarificationAndRefusalNeverRunMetrics() {
        when(planner.plan(any(), same(tools)))
                .thenReturn(new ReportPlanner.Clarify("period"), new ReportPlanner.Refuse());

        assertEquals(new ReportService.NeedsInput("period"), service.fromChat(context, "月报", tools, null));
        assertEquals(new ReportService.Rejected(ReportService.Reason.UNSUPPORTED_REQUEST),
                service.fromChat(context, "改写成交额", tools, null));
        verifyNoInteractions(metrics, renderer, verifier, reports);
    }

    @Test
    void invalidSpecStopsBeforeCalculation() {
        when(validator.isValid(context, spec)).thenReturn(false);
        assertEquals(new ReportService.Rejected(ReportService.Reason.INVALID_PLAN),
                service.fromForm(context, spec, true));
        verifyNoInteractions(planner, metrics, renderer, verifier, reports);
    }

    @Test
    void failedChecksNeverPublishOrRetryWithAnUnverifiedTable() {
        allowCalculation();
        when(renderer.renderHtml(spec, cells)).thenReturn("月报");
        when(verifier.matchesOutput(spec, cells, "月报", false)).thenReturn(false, true);
        when(verifier.matchesSnapshot(context, spec, cells)).thenReturn(false);

        assertEquals(new ReportService.Rejected(ReportService.Reason.INVALID_OUTPUT),
                service.fromForm(context, spec, true));
        assertEquals(new ReportService.Rejected(ReportService.Reason.SOURCE_MISMATCH),
                service.fromForm(context, spec, true));
        verify(renderer, never()).renderTable(anyMap());
        verifyNoInteractions(reports);
    }

    @Test
    void offlineRequiresConfirmedInputsAndVerifiesTheTableWithoutCreatingAVersion() {
        when(planner.plan(any(), same(tools))).thenReturn(new ReportPlanner.Unavailable());
        assertEquals(new ReportService.NeedsInput("form"), service.fromChat(context, "月报", tools, null));
        verifyNoInteractions(metrics);

        allowCalculation();
        String table = "<table><tr><td>10</td></tr></table>";
        when(renderer.renderTable(cells)).thenReturn(table);
        when(verifier.matchesOutput(spec, cells, table, true)).thenReturn(true);
        when(verifier.matchesSnapshot(context, spec, cells)).thenReturn(false, true);
        assertEquals(new ReportService.Rejected(ReportService.Reason.SOURCE_MISMATCH),
                service.fromForm(context, spec, false));
        assertEquals(new ReportService.TableOnly(table), service.fromChat(context, "月报", tools, spec));
        verify(renderer, never()).renderHtml(any(), anyMap());
        verifyNoInteractions(reports);
    }
}
