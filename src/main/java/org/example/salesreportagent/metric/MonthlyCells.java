package org.example.salesreportagent.metric;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.domain.ReportSpec.Metric;
import org.example.salesreportagent.domain.SalesOrder;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.example.salesreportagent.domain.ReportSpec.Metric.*;

/** 一次计算创建一个索引。比例通过 inputKeys 关联原值，源字段与条件可定位到快照记录。 */
final class MonthlyCells {
    final Map<String, ReportCell> cells = new LinkedHashMap<>();
    private final long datasetId;
    private final YearMonth month;
    private final Map<String, String> conditions = new LinkedHashMap<>();

    MonthlyCells(long datasetId, YearMonth month, Map<Dimension, String> filters) {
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
        List<SalesOrder> rows = MetricService.inMonth(filtered, base);
        Totals totals = new Totals();
        rows.forEach(totals::add);
        String unavailable = null;
        if (rows.isEmpty()) unavailable = "对比期无记录";
        else if (!confirmed && !MetricService.missingDays(base, coverage).isEmpty()) unavailable = "对比期覆盖不完整";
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

    /** 导入时已校验一单一行，此处按状态分别累计成交与全额退款。 */
    static class Totals {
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
}
