package org.example.salesreportagent.metric;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.SalesOrder;
import org.example.salesreportagent.metric.MonthlyCells.Totals;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.example.salesreportagent.domain.ReportSpec.Metric.MOM;
import static org.example.salesreportagent.domain.ReportSpec.Metric.YOY;

@Service
@RequiredArgsConstructor
public class MetricService {
    /** 本地核对用的中间结果，不代表已经通过独立复算。 */
    public record MonthlyPreview(long datasetId, YearMonth month, List<LocalDate> missingDays,
                                 Map<String, ReportCell> cells) {}

    private final OrderSnapshotStore store;

    public MonthlyPreview preview(DatasetSnapshot snapshot, YearMonth month,
                                  Map<Dimension, String> filters, boolean coverageConfirmed) {
        Dimension group = hasColumn(snapshot, Dimension.CATEGORY) ? Dimension.CATEGORY : null;
        return summarize(snapshot, month, filters, group, true, coverageConfirmed);
    }

    public Map<String, ReportCell> calculate(ReportContext context, ReportSpec spec) {
        if (spec.periodRef() == null) throw invalid("缺少期间引用");
        var period = context.periods().get(spec.periodRef());
        if (period == null || spec.template() != ReportSpec.Template.MONTHLY
                || period.start().getDayOfMonth() != 1
                || !period.end().equals(YearMonth.from(period.start()).atEndOfMonth())) {
            throw invalid("请选择一个完整自然月");
        }
        Map<Dimension, String> filters = new EnumMap<>(Dimension.class);
        spec.filters().forEach((dimension, ref) -> {
            var filter = context.filterValues().get(ref);
            if (filter == null || filter.dimension() != dimension) throw invalid("筛选引用无效");
            filters.put(dimension, filter.value());
        });
        var result = summarize(context.snapshot(), YearMonth.from(period.start()), filters,
                spec.groupBy(), spec.sections().contains(ReportSpec.Section.TREND), context.coverageConfirmed());
        if (!context.coverageConfirmed() && !result.missingDays().isEmpty() && !result.cells().isEmpty()) {
            throw invalid("本期存在缺日，请先确认数据覆盖范围");
        }
        return result.cells();
    }

    private MonthlyPreview summarize(DatasetSnapshot snapshot, YearMonth month, Map<Dimension, String> filters,
                                     Dimension group, boolean trend, boolean confirmed) {
        if (group != null && !hasColumn(snapshot, group)) throw invalid("数据中没有所选分组列");
        filters.forEach((dimension, value) -> {
            if (!hasColumn(snapshot, dimension) || value == null || value.isBlank()) {
                throw invalid("缺少筛选列或筛选值：" + dimension);
            }
        });
        List<SalesOrder> orders = store.read(snapshot);
        // 先检查整个文件的日期覆盖。渠道某日无成交不等于源文件缺少当天数据。
        Set<LocalDate> coverage = orders.stream().map(SalesOrder::orderDate).collect(Collectors.toSet());
        var missing = missingDays(month, coverage);
        var filtered = orders.stream().filter(order -> filters.entrySet().stream()
                .allMatch(f -> f.getValue().equals(order.dimension(f.getKey())))).toList();
        var current = inMonth(filtered, month);
        if (current.isEmpty()) return new MonthlyPreview(snapshot.id(), month, missing, Map.of());

        var index = new MonthlyCells(snapshot.id(), month, filters);
        var sales = new Totals();
        Map<LocalDate, Totals> daily = new TreeMap<>();
        Map<String, Totals> grouped = new TreeMap<>();
        for (var order : current) {
            sales.add(order);
            if (trend) daily.computeIfAbsent(order.orderDate(), day -> new Totals()).add(order);
            if (group != null) grouped.computeIfAbsent(order.dimension(group), label -> new Totals()).add(order);
        }
        index.overview(sales);
        boolean comparable = confirmed || missing.isEmpty();
        index.compare("previous", MOM, month.minusMonths(1), filtered, coverage, comparable, confirmed);
        index.compare("lastYear", YOY, month.minusYears(1), filtered, coverage, comparable, confirmed);
        if (trend) {
            for (int day = 1; day <= month.lengthOfMonth(); day++) {
                LocalDate date = month.atDay(day);
                Totals totals = daily.getOrDefault(date, new Totals());
                index.sales("daily." + date, totals, date, date, Map.of(),
                        confirmed || coverage.contains(date) ? null : "该日缺少源记录");
            }
        }
        if (group != null) grouped.forEach((label, totals) -> index.group(group, label, totals));
        return new MonthlyPreview(snapshot.id(), month, missing, index.cells);
    }

    private static boolean hasColumn(DatasetSnapshot snapshot, Dimension dimension) {
        return snapshot.columns().stream().anyMatch(c -> c.code().equalsIgnoreCase(dimension.name()));
    }

    static List<SalesOrder> inMonth(List<SalesOrder> orders, YearMonth month) {
        return orders.stream().filter(o -> YearMonth.from(o.orderDate()).equals(month)).toList();
    }

    static List<LocalDate> missingDays(YearMonth month, Set<LocalDate> coverage) {
        return month.atDay(1).datesUntil(month.plusMonths(1).atDay(1)).filter(d -> !coverage.contains(d)).toList();
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.valueOf(422), reason);
    }
}
