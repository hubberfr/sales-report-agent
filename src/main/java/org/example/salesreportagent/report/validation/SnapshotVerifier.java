package org.example.salesreportagent.report.validation;

import lombok.RequiredArgsConstructor;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportContext;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.SalesOrder;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

import static org.example.salesreportagent.domain.ReportSpec.Metric.*;

/**
 * 只校验渲染前的数字。重读冻结快照，按订单直接复算，不能调用 MetricService 或复用其合计。
 * 同时检查预期键集合、口径、单位、分组与依赖键，等值错期同样拒绝。
 */
@Component
@RequiredArgsConstructor
public class SnapshotVerifier {
    private final OrderSnapshotStore store;

    public boolean matchesSnapshot(ReportContext context, ReportSpec spec, Map<String, ReportCell> cells) {
        var month = YearMonth.from(context.periods().get(spec.periodRef()).start());
        var rows = store.read(context.snapshot());
        Set<LocalDate> dates = new HashSet<>();
        var filters = new LinkedHashMap<String, String>();
        spec.filters().forEach((dim, ref) -> filters.put(dim.name().toLowerCase(Locale.ROOT),
                context.filterValues().get(ref).value()));
        var periods = List.of(month, month.minusMonths(1), month.minusYears(1));
        var sums = new HashMap<YearMonth, Sum>();
        var days = new HashMap<LocalDate, Sum>();
        var groups = new HashMap<String, Sum>();
        for (var row : rows) {
            dates.add(row.orderDate());
            var period = YearMonth.from(row.orderDate());
            if (!periods.contains(period) || !matches(row, filters)) continue;
            sums.computeIfAbsent(period, k -> new Sum()).include(row);
            if (!period.equals(month)) continue;
            days.computeIfAbsent(row.orderDate(), k -> new Sum()).include(row);
            if (spec.groupBy() != null) {
                groups.computeIfAbsent(row.dimension(spec.groupBy()), k -> new Sum()).include(row);
            }
        }

        Sum total = sums.get(month);
        if (total == null || !complete(context, month, dates)) return false;
        var check = new Check(cells, context.snapshot().id(), month, filters);
        check.sales("sales", total, month.atDay(1), month.atEndOfMonth(), filters, true);
        check.count("orders", ORDER_COUNT, total.paid, "paid,shipped");
        check.count("refundOrders", REFUND_COUNT, total.refunds, "refunded");
        check.count("refundBase", REFUND_BASE_COUNT, total.paid + total.refunds, "paid,shipped,refunded");
        check.ratio("avgOrder", AVG_ORDER, total.amount(), BigDecimal.valueOf(total.paid),
                "sales", "orders");
        check.ratio("refundRate", REFUND_ORDER_RATE, BigDecimal.valueOf(total.refunds),
                BigDecimal.valueOf(total.paid + total.refunds), "refundOrders", "refundBase");

        for (YearMonth base : periods.subList(1, 3)) {
            boolean previous = base.equals(month.minusMonths(1));
            String key = previous ? "previous.sales" : "lastYear.sales";
            Sum sum = sums.getOrDefault(base, new Sum());
            boolean available = sums.containsKey(base) && complete(context, base, dates);
            check.sales(key, sum, base.atDay(1), base.atEndOfMonth(), filters, available);
            check.ratio(previous ? "mom" : "yoy", previous ? MOM : YOY,
                    total.amount().subtract(sum.amount()), available ? sum.amount() : BigDecimal.ZERO, "sales", key);
        }
        if (spec.sections().contains(ReportSpec.Section.TREND)) {
            for (int i = 1; i <= month.lengthOfMonth(); i++) {
                var date = month.atDay(i);
                check.sales("daily." + date, days.getOrDefault(date, new Sum()), date, date, filters, true);
            }
        }
        groups.forEach((label, sum) -> {
            String field = spec.groupBy().name().toLowerCase(Locale.ROOT);
            String key = field + "." + label;
            var conditions = new HashMap<>(filters);
            conditions.put(field, label);
            check.sales(key + ".sales", sum, month.atDay(1), month.atEndOfMonth(), conditions, true);
            check.ratio(key + ".share", SHARE, sum.amount(), total.amount(), key + ".sales", "sales");
        });
        return check.valid && check.checked == cells.size();
    }

    private static boolean matches(SalesOrder row, Map<String, String> filter) {
        return Objects.equals(filter.getOrDefault("channel", row.channel()), row.channel())
                && Objects.equals(filter.getOrDefault("region", row.region()), row.region())
                && Objects.equals(filter.getOrDefault("category", row.category()), row.category());
    }

    private static boolean complete(ReportContext context, YearMonth month, Set<LocalDate> dates) {
        return context.coverageConfirmed() || month.atDay(1).datesUntil(month.plusMonths(1).atDay(1))
                .allMatch(dates::contains);
    }

    // 用整数分复算，避免和生产端共用金额汇总路径。单笔金额上限与行数上限允许总分值超出 long。
    private static class Sum {
        java.math.BigInteger cents = java.math.BigInteger.ZERO;
        int paid;
        int refunds;

        void include(SalesOrder row) {
            switch (row.status()) {
                case PAID, SHIPPED -> {
                    cents = cents.add(row.amount().movePointRight(2).toBigIntegerExact());
                    paid++;
                }
                case REFUNDED -> refunds++;
                case CANCELLED -> { }
            }
        }

        BigDecimal amount() {
            return new BigDecimal(cents, 2);
        }
    }

    @RequiredArgsConstructor
    private static class Check {
        final Map<String, ReportCell> cells;
        final long datasetId;
        final YearMonth month;
        final Map<String, String> filters;
        boolean valid = true;
        int checked;

        void sales(String key, Sum total, LocalDate start, LocalDate end, Map<String, String> filters, boolean available) {
            var scope = new HashMap<>(filters);
            scope.put("status", "paid,shipped");
            var source = new ReportCell.Source(datasetId, List.of("order_date", "status", "amount"),
                    start, end, scope, "", total.paid);
            match(key, VALID_SALES, available ? total.amount() : null, "元", source, List.of());
        }

        void count(String key, ReportSpec.Metric metric, int number, String statuses) {
            var scope = new HashMap<>(filters);
            scope.put("status", statuses);
            var source = new ReportCell.Source(datasetId, List.of("order_date", "status", "order_id"),
                    month.atDay(1), month.atEndOfMonth(), scope, "", number);
            match(key, metric, BigDecimal.valueOf(number), "单", source, List.of());
        }

        void ratio(String key, ReportSpec.Metric metric, BigDecimal numerator, BigDecimal denominator,
                   String left, String right) {
            var origin = cells.get(left);
            if (origin == null) {
                valid = false;
                return;
            }
            boolean percent = metric != AVG_ORDER;
            BigDecimal result = denominator.signum() == 0 ? null
                    : numerator.multiply(BigDecimal.valueOf(percent ? 100 : 1)).divide(denominator, 2, RoundingMode.HALF_UP);
            match(key, metric, result, percent ? "%" : "元/单", origin.source(), List.of(left, right));
        }

        void match(String key, ReportSpec.Metric metric, BigDecimal expected, String unit,
                   ReportCell.Source source, List<String> inputs) {
            var actual = cells.get(key);
            checked++;
            valid &= actual != null && actual.metric() == metric && actual.unit().equals(unit)
                    && Objects.equals(expected, actual.value()) && actual.inputKeys().equals(inputs)
                    && actual.source().datasetId() == source.datasetId()
                    && actual.source().start().equals(source.start()) && actual.source().end().equals(source.end())
                    && actual.source().conditions().equals(source.conditions())
                    && actual.source().rowCount() == source.rowCount() && actual.source().fields().equals(source.fields());
        }
    }
}
