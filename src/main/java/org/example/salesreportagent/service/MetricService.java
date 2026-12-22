package org.example.salesreportagent.service;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.domain.ReportSpec.Metric;
import org.example.salesreportagent.domain.SalesOrder;
import org.example.salesreportagent.repository.OrderSnapshotStore;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import static org.example.salesreportagent.domain.ReportSpec.Metric.*;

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
                spec.groupBy(), spec.sections().contains(ReportSpec.Section.TREND), false);
        if (!result.missingDays().isEmpty() && !result.cells().isEmpty()) {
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

        var index = new CellIndex(snapshot.id(), month, filters);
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

    private static List<SalesOrder> inMonth(List<SalesOrder> orders, YearMonth month) {
        return orders.stream().filter(o -> YearMonth.from(o.orderDate()).equals(month)).toList();
    }

    private static List<LocalDate> missingDays(YearMonth month, Set<LocalDate> coverage) {
        return month.atDay(1).datesUntil(month.plusMonths(1).atDay(1)).filter(d -> !coverage.contains(d)).toList();
    }

    private static ResponseStatusException invalid(String reason) {
        return new ResponseStatusException(HttpStatus.valueOf(422), reason);
    }

    /** 导入时已校验一单一行，此处按状态分别累计成交与全额退款。 */
    private static class Totals {
        BigDecimal amount = BigDecimal.ZERO.setScale(2);
        int paid;
        int refunded;

        void add(SalesOrder order) {
            if (order.isSale()) {
                amount = amount.add(order.amount());
                paid++;
            } else if (order.status() == SalesOrder.Status.REFUNDED) {
                refunded++;
            }
        }
    }

    /** 一次计算创建一个索引。比例通过 inputKeys 关联原值，源字段与条件可定位到快照记录。 */
    private static class CellIndex {
        private final Map<String, ReportCell> cells = new LinkedHashMap<>();
        private final long datasetId;
        private final YearMonth month;
        private final Map<String, String> conditions = new LinkedHashMap<>();

        CellIndex(long datasetId, YearMonth month, Map<Dimension, String> filters) {
            this.datasetId = datasetId;
            this.month = month;
            filters.forEach((dim, value) -> conditions.put(dim.name().toLowerCase(Locale.ROOT), value));
        }

        void overview(Totals total) {
            sales("sales", total, month.atDay(1), month.atEndOfMonth(), Map.of(), null);
            count("orders", ORDER_COUNT, total.paid, "paid,shipped");
            count("refundOrders", REFUND_COUNT, total.refunded, "refunded");
            count("refundBase", REFUND_BASE_COUNT, total.paid + total.refunded, "paid,shipped,refunded");
            ratio("avgOrder", AVG_ORDER, "sales", "orders", null);
            ratio("refundRate", REFUND_ORDER_RATE, "refundOrders", "refundBase", null);
        }

        void compare(String prefix, Metric metric, YearMonth base, List<SalesOrder> filtered,
                     Set<LocalDate> coverage, boolean comparable, boolean confirmed) {
            List<SalesOrder> rows = inMonth(filtered, base);
            Totals totals = new Totals();
            rows.forEach(totals::add);
            String unavailable = null;
            if (rows.isEmpty()) unavailable = "对比期无记录";
            else if (!confirmed && !missingDays(base, coverage).isEmpty()) unavailable = "对比期覆盖不完整";
            String key = prefix + ".sales";
            sales(key, totals, base.atDay(1), base.atEndOfMonth(), Map.of(), unavailable);
            ratio(metric == MOM ? "mom" : "yoy", metric, "sales", key,
                    comparable ? unavailable : "本期覆盖未确认");
        }

        void group(Dimension dimension, String label, Totals totals) {
            String field = dimension.name().toLowerCase(Locale.ROOT);
            String prefix = field + "." + label;
            sales(prefix + ".sales", totals, month.atDay(1), month.atEndOfMonth(), Map.of(field, label), null);
            ratio(prefix + ".share", SHARE, prefix + ".sales", "sales", null);
        }

        void sales(String key, Totals totals, LocalDate start, LocalDate end,
                   Map<String, String> group, String unavailable) {
            var scope = new LinkedHashMap<>(conditions);
            scope.putAll(group);
            scope.put("status", "paid,shipped");
            var source = new ReportCell.Source(datasetId, List.of("order_date", "status", "amount"),
                    start, end, scope, unavailable == null ? "sales-v1 有效订单金额求和" : unavailable, totals.paid);
            cells.put(key, new ReportCell(VALID_SALES, unavailable == null ? totals.amount : null,
                    "元", source, List.of()));
        }

        void count(String key, Metric metric, int count, String statuses) {
            var scope = new LinkedHashMap<>(conditions);
            scope.put("status", statuses);
            var source = new ReportCell.Source(datasetId, List.of("order_date", "status", "order_id"),
                    month.atDay(1), month.atEndOfMonth(), scope, "sales-v1 订单号去重计数", count);
            cells.put(key, new ReportCell(metric, BigDecimal.valueOf(count), "单", source, List.of()));
        }

        void ratio(String key, Metric metric, String left, String right, String unavailable) {
            ReportCell a = cells.get(left);
            ReportCell b = cells.get(right);
            boolean growth = metric == MOM || metric == YOY;
            boolean percent = metric != AVG_ORDER;
            String rule = growth ? "(本期 - 基期) ÷ 基期" : "分子 ÷ 分母";
            BigDecimal value = null;
            if (unavailable != null) {
                rule = unavailable;
            } else if (b.value().signum() == 0) {
                rule = "分母为零";
            } else {
                BigDecimal numerator = growth ? a.value().subtract(b.value()) : a.value();
                if (percent) numerator = numerator.movePointRight(2);
                value = numerator.divide(b.value(), 2, RoundingMode.HALF_UP);
                if (percent) rule += " × 100%";
            }
            var origin = a.source();
            var source = new ReportCell.Source(datasetId, origin.fields(), origin.start(), origin.end(),
                    origin.conditions(), rule, origin.rowCount());
            cells.put(key, new ReportCell(metric, value, percent ? "%" : "元/单", source, List.of(left, right)));
        }
    }
}
