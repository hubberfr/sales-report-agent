package org.example.salesreportagent.metric;

import org.example.salesreportagent.dataset.OrderFixtures;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.SalesOrder;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.example.salesreportagent.domain.ReportSpec.Dimension.CHANNEL;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MonthlyMetricServiceTests {
    private final OrderSnapshotStore store = mock(OrderSnapshotStore.class);
    private final MetricService service = new MetricService(store);
    private final YearMonth month = YearMonth.of(2026, 11);
    private final DatasetSnapshot dataset = new DatasetSnapshot(7, 41, Path.of("unused"),
            List.of(new DatasetSnapshot.Column("category", "TEXT", DatasetSnapshot.Role.DIMENSION),
                    new DatasetSnapshot.Column("channel", "TEXT", DatasetSnapshot.Role.DIMENSION)));

    private void sample() throws Exception {
        var orders = OrderFixtures.sample();
        assertEquals(4216, orders.size());
        when(store.read(dataset)).thenReturn(orders);
    }

    @Test
    void computesMonthlyFiguresDailyTrendAndCategoryShares() throws Exception {
        sample();
        var result = service.preview(dataset, month, Map.of(), false);
        assertTrue(result.missingDays().isEmpty());
        var cells = result.cells();
        Map.of("sales", "1486980.00", "orders", "1005", "avgOrder", "1479.58",
                "refundOrders", "89", "refundBase", "1094", "refundRate", "8.14",
                "mom", "25.80", "yoy", "22.15", "category.手机数码.sales", "880160.00",
                "category.手机数码.share", "59.19").forEach((k, v) -> assertEquals(new BigDecimal(v), cells.get(k).value(), k));
        assertEquals(List.of("refundOrders", "refundBase"), cells.get("refundRate").inputKeys());
        assertEquals(List.of("category.手机数码.sales", "sales"), cells.get("category.手机数码.share").inputKeys());
        var daily = cells.entrySet().stream().filter(e -> e.getKey().startsWith("daily.")).toList();
        assertEquals(30, daily.size());
        assertEquals(cells.get("sales").value(), daily.stream().map(e -> e.getValue().value())
                .reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(month.atDay(11), cells.get("daily.2026-11-11").source().start());
    }

    @Test
    void resolvesLocalReferencesAndUsesIdenticalFiltersOnBothBases() throws Exception {
        sample();
        var context = new ReportContext(dataset, null, null,
                Map.of("P", new ReportContext.Period(month.atDay(1), month.atEndOfMonth())),
                Map.of("C", new ReportContext.FilterValue(CHANNEL, "APP")));
        var spec = new ReportSpec(ReportSpec.Template.MONTHLY, "P", Map.of(CHANNEL, "C"),
                List.of(ReportSpec.Metric.MOM, ReportSpec.Metric.YOY), null,
                List.of(ReportSpec.Section.METRICS), ReportSpec.Chart.NONE, null);
        var cells = service.calculate(context, spec);
        Map.of("sales", "822827.00", "orders", "551", "previous.sales", "648412.00",
                "lastYear.sales", "631655.00", "mom", "26.90", "yoy", "30.27",
                "refundRate", "7.71", "avgOrder", "1493.33").forEach((k, v) -> {
            ReportCell cell = cells.get(k);
            assertEquals(new BigDecimal(v), cell.value(), k);
            assertEquals("APP", cell.source().conditions().get("channel"));
            assertEquals(dataset.id(), cell.source().datasetId());
        });
        assertEquals(List.of("sales", "previous.sales"), cells.get("mom").inputKeys());
        assertEquals(month.minusMonths(1).atDay(1), cells.get("previous.sales").source().start());
        assertEquals(month.minusYears(1).atEndOfMonth(), cells.get("lastYear.sales").source().end());
        assertThrows(ResponseStatusException.class, () -> service.calculate(
                new ReportContext(dataset, null, null, context.periods(), Map.of()), spec));
    }

    @Test
    void distinguishesZeroMissingAndNoMatchingOrders() {
        var cancelled = order(1, "30", SalesOrder.Status.CANCELLED);
        var refunded = order(2, "12", SalesOrder.Status.REFUNDED);
        when(store.read(dataset)).thenReturn(List.of(cancelled, refunded));
        var preview = service.preview(dataset, month, Map.of(), false);
        assertEquals(28, preview.missingDays().size());
        var cells = preview.cells();
        assertEquals(new BigDecimal("0.00"), cells.get("sales").value());
        assertEquals(new BigDecimal("100.00"), cells.get("refundRate").value());
        for (String key : List.of("avgOrder", "mom", "yoy", "category.A.share", "daily.2026-11-03")) {
            assertNull(cells.get(key).value(), key);
        }
        assertTrue(service.preview(dataset, month, Map.of(CHANNEL, "其他"), true).cells().isEmpty());
        assertThrows(ResponseStatusException.class, () ->
                service.preview(dataset, month, Map.of(ReportSpec.Dimension.REGION, "华东"), true));
    }

    @Test
    void roundsOnlyTheFinalAverageAndExcludesCancelledOrders() {
        when(store.read(dataset)).thenReturn(List.of(order(1, "0.01", SalesOrder.Status.PAID),
                order(2, "0.02", SalesOrder.Status.SHIPPED), order(3, "99.99", SalesOrder.Status.CANCELLED)));
        var cells = service.preview(dataset, month, Map.of(), true).cells();
        assertEquals(new BigDecimal("0.03"), cells.get("sales").value());
        assertEquals(new BigDecimal("0.02"), cells.get("avgOrder").value());
        assertEquals(new BigDecimal("0.00"), cells.get("daily.2026-11-04").value());
    }

    @Test
    void handlesMissingCoverageCrossYearAndZeroBaseSeparately() {
        YearMonth january = YearMonth.of(2027, 1);
        var jan = new SalesOrder(2, "01", january.atDay(1), new BigDecimal("120.00"),
                SalesOrder.Status.PAID, null, "A", "APP");
        var dec = new SalesOrder(3, "02", january.minusMonths(1).atDay(1), new BigDecimal("100.00"),
                SalesOrder.Status.SHIPPED, null, "A", "APP");
        when(store.read(dataset)).thenReturn(List.of(jan, dec));
        assertNull(service.preview(dataset, january, Map.of(), false).cells().get("mom").value());
        var cells = service.preview(dataset, january, Map.of(), true).cells();
        assertEquals(new BigDecimal("20.00"), cells.get("mom").value());
        assertNull(cells.get("yoy").value());
        assertEquals("对比期无记录", cells.get("yoy").source().rule());

        var zero = new SalesOrder(4, "03", dec.orderDate(), BigDecimal.ZERO,
                SalesOrder.Status.CANCELLED, null, "A", "APP");
        when(store.read(dataset)).thenReturn(List.of(jan, zero));
        var result = service.preview(dataset, january, Map.of(), true).cells();
        assertEquals(new BigDecimal("0.00"), result.get("previous.sales").value());
        assertNull(result.get("mom").value());
        assertEquals("分母为零", result.get("mom").source().rule());
    }

    private SalesOrder order(int day, String amount, SalesOrder.Status status) {
        return new SalesOrder(day + 1, "id" + day, month.atDay(day), new BigDecimal(amount), status, null, "A", "APP");
    }
}
