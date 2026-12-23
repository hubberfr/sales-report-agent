package org.example.salesreportagent.report;

import org.example.salesreportagent.dataset.DatasetService;
import org.example.salesreportagent.dataset.OrderFixtures;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.SalesOrder;
import org.example.salesreportagent.metric.MetricService;
import org.example.salesreportagent.report.validation.SnapshotVerifier;
import org.example.salesreportagent.report.validation.SpecValidator;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.example.salesreportagent.domain.ReportSpec.Dimension.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReportPreparationTests {
    private static final YearMonth MONTH = YearMonth.of(2026, 11);
    private final DatasetSnapshot snapshot = new DatasetSnapshot(7, 41, Path.of("private.json"),
            List.of("order_id", "order_date", "amount", "status", "category", "channel").stream()
                    .map(c -> new DatasetSnapshot.Column(c, "TEXT", DatasetSnapshot.Role.DIMENSION)).toList());
    private final OrderSnapshotStore store = mock(OrderSnapshotStore.class);
    private final DatasetService datasets = mock(DatasetService.class);
    private final MetricService metrics = new MetricService(store);
    private final SnapshotVerifier verifier = new SnapshotVerifier(store);
    private final ReportPreparationService service =
            new ReportPreparationService(datasets, new SpecValidator(), metrics, verifier);

    @Test
    void preparesConsistentKeysWithRealFiltersOnlyOnTheServer() throws Exception {
        when(datasets.load(41)).thenReturn(snapshot);
        when(store.read(snapshot)).thenReturn(OrderFixtures.sample());
        var data = service.monthly(41, new MonthlyRequest(MONTH, "APP", null, null, null, null, false));
        assertEquals("APP", data.filters().get(CHANNEL));
        assertNotEquals("APP", data.spec().filters().get(CHANNEL));
        assertEquals(new BigDecimal("822827.00"), data.cells().get("sales").value());
        assertEquals(new BigDecimal("26.90"), data.cells().get("mom").value());
        assertEquals("手机数码", data.groups().getFirst().label());
        assertTrue(data.cells().keySet().containsAll(data.summaryKeys()));
        assertEquals(30, data.trend().size());
        for (int i = 1; i <= 30; i++) {
            var day = data.trend().get(i - 1);
            assertEquals(MONTH.atDay(i), day.date());
            assertEquals(day.date(), data.cells().get(day.salesKey()).source().start());
        }
        for (var group : data.groups()) {
            var share = data.cells().get(group.shareKey());
            assertEquals(List.of(group.salesKey(), "sales"), share.inputKeys());
            assertEquals(group.label(), share.source().conditions().get("category"));
        }
        verify(store, times(2)).read(snapshot);
    }

    @Test
    void rejectsOneCentWrongPeriodMissingKeyAndInventedNumber() {
        var rows = List.of(order(MONTH), order(MONTH.minusMonths(1)));
        when(store.read(snapshot)).thenReturn(rows);
        var ctx = new ReportContext(snapshot, null, null,
                Map.of("P", new ReportContext.Period(MONTH.atDay(1), MONTH.atEndOfMonth())), Map.of(), true);
        var spec = new ReportSpec(ReportSpec.Template.MONTHLY, "P", Map.of(),
                List.of(ReportSpec.Metric.VALID_SALES), null, List.of(ReportSpec.Section.SOURCES),
                ReportSpec.Chart.NONE, null);
        var cells = new HashMap<>(metrics.calculate(ctx, spec));
        assertTrue(verifier.matchesSnapshot(ctx, spec, cells));
        var total = cells.get("sales");
        cells.put("sales", new ReportCell(total.metric(), new BigDecimal("100.01"),
                total.unit(), total.source(), total.inputKeys()));
        assertFalse(verifier.matchesSnapshot(ctx, spec, cells));
        assertEquals(total.value(), cells.get("previous.sales").value());
        cells.put("sales", cells.get("previous.sales"));
        assertFalse(verifier.matchesSnapshot(ctx, spec, cells));
        cells.remove("sales");
        assertFalse(verifier.matchesSnapshot(ctx, spec, cells));
        cells.put("sales", total);
        cells.put("profit", total);
        assertFalse(verifier.matchesSnapshot(ctx, spec, cells));
    }

    @Test
    void requiresValidDimensionsAndExplicitCoverageConfirmation() {
        when(datasets.load(41)).thenReturn(snapshot);
        when(store.read(snapshot)).thenReturn(List.of(order(MONTH)));
        assertThrows(ResponseStatusException.class, () ->
                service.monthly(41, new MonthlyRequest(MONTH, null, null, null, REGION, null, true)));
        verifyNoInteractions(store);
        assertThrows(ResponseStatusException.class, () ->
                service.monthly(41, new MonthlyRequest(MONTH, null, null, null, null, null, false)));
        var data = service.monthly(41, new MonthlyRequest(MONTH, null, null, null, null, null, true));
        assertNull(data.cells().get("mom").value());
        assertEquals(30, data.trend().size());
        assertEquals(new BigDecimal("0.00"), data.cells().get("daily.2026-11-02").value());
    }

    private SalesOrder order(YearMonth month) {
        return new SalesOrder(2, month.toString(), month.atDay(1), new BigDecimal("100.00"),
                SalesOrder.Status.PAID, null, "A", "APP");
    }
}
