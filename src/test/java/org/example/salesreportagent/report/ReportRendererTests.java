package org.example.salesreportagent.report;

import org.example.salesreportagent.dataset.DatasetService;
import org.example.salesreportagent.dataset.OrderFixtures;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.metric.MetricService;
import org.example.salesreportagent.report.model.PreparedReport;
import org.example.salesreportagent.report.render.ReportRenderer;
import org.example.salesreportagent.report.validation.ReportOutputVerifier;
import org.example.salesreportagent.report.validation.SnapshotVerifier;
import org.example.salesreportagent.report.validation.SpecValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportRendererTests {
    private final ObjectMapper json = new ObjectMapper();
    private final ReportRenderer renderer = new ReportRenderer(json);
    private final ReportOutputVerifier outputVerifier = new ReportOutputVerifier(json);
    private PreparedReport data;

    @BeforeEach
    void prepare() throws Exception {
        var snapshot = new DatasetSnapshot(7, 41, Path.of("private.json"),
                List.of("order_id", "order_date", "amount", "status", "region", "category", "channel")
                        .stream()
                        .map(code -> new DatasetSnapshot.Column(code, "TEXT", DatasetSnapshot.Role.DIMENSION))
                        .toList());
        var store = mock(OrderSnapshotStore.class);
        var datasets = mock(DatasetService.class);
        when(datasets.load(41)).thenReturn(snapshot);
        when(store.read(snapshot)).thenReturn(OrderFixtures.sample());
        var preparation = new ReportPreparationService(datasets, new SpecValidator(),
                new MetricService(store), new SnapshotVerifier(store));
        data = preparation.monthly(41, new MonthlyRequest(
                YearMonth.of(2026, 11), null, null, null, null, null, false));
    }

    @Test
    void rendersSelfContainedOfflineHtmlWithControlledWording() {
        String html = renderer.renderHtml(data);

        assertTrue(html.contains("data-cell=\"sales\""));
        assertTrue(html.contains("1,486,980.00"));
        assertTrue(html.contains("25.80%"));
        assertTrue(html.contains("id=\"trend-chart\""));
        assertTrue(html.contains("echarts"));
        assertTrue(html.contains("环比增长"));
        assertTrue(html.contains("同比增长"));
        assertFalse(html.contains("<script src="));
        assertFalse(html.contains("<link"));
        assertEquals(List.of(), outputVerifier.verify(data, html, false));
    }

    @Test
    void catchesChangedCellValueAndPeriod() {
        String html = renderer.renderHtml(data);

        String wrongValue = html.replace(">1,486,980.00<", ">1,486,980.01<");
        assertFalse(outputVerifier.verify(data, wrongValue, false).isEmpty());

        String wrongPeriod = html.replaceFirst(
                "data-period=\"2026-11-01\\.\\.2026-11-30\"",
                "data-period=\"2026-10-01..2026-10-31\"");
        var periodProblems = outputVerifier.verify(data, wrongPeriod, false);
        assertTrue(periodProblems.stream().anyMatch(problem -> problem.contains("期间标记")));
    }

    @Test
    void catchesExtraNumberRemovedCellAndChangedChartValue() {
        String html = renderer.renderHtml(data);

        var extra = outputVerifier.verify(data,
                html.replace("</main>", "<p>额外利润 3,000,000 元</p></main>"), false);
        assertTrue(extra.stream().anyMatch(problem -> problem.contains("3,000,000")));

        var removed = outputVerifier.verify(data,
                html.replace("data-cell=\"orders\"", "data-cell=\"orders_removed\""), false);
        assertTrue(removed.stream().anyMatch(problem -> problem.contains("页面缺少指标：orders")));

        String changedChart = html.replaceFirst("\"value\":[0-9.]+", "\"value\":1");
        var chartProblems = outputVerifier.verify(data, changedChart, false);
        assertTrue(chartProblems.stream().anyMatch(problem -> problem.contains("图表")));
    }

    @Test
    void tableOnlyRenderingHasNoChartOrExternalScripts() {
        String table = renderer.renderTable(data);

        assertTrue(table.contains("data-cell=\"sales\""));
        assertFalse(table.contains("echarts"));
        assertFalse(table.contains("trend-chart"));
        assertEquals(List.of(), outputVerifier.verify(data, table, true));
    }
}
