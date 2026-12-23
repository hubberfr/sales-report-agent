package org.example.salesreportagent.report.render;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.domain.ReportSpec.Metric;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** HTML 里单个数字的统一展示格式。渲染和成品核验共用它，避免同一个数字出现两种写法。 */
public final class ReportText {
    private ReportText() {
    }

    /** 数字 token：支持千分位、小数和百分号；不把 sales-v1 这类标识里的数字当业务数字。 */
    private static final Pattern NUMBER =
            Pattern.compile("(?<![A-Za-z0-9])\\d[\\d,]*(?:\\.\\d+)?%?");

    public static String value(ReportCell cell) {
        if (cell.value() == null) {
            return "—";
        }
        // 环比和同比的方向由单独的“增长/下降/持平”表达，数值只展示绝对值。
        BigDecimal value = signedRate(cell.metric()) ? cell.value().abs() : cell.value();
        return switch (cell.unit()) {
            case "%" -> String.format(Locale.US, "%.2f%%", value);
            case "单" -> String.format(Locale.US, "%,d", value.longValueExact());
            case "元", "元/单" -> String.format(Locale.US, "%,.2f", value);
            default -> value.toPlainString();
        };
    }

    public static boolean signedRate(Metric metric) {
        return metric == Metric.MOM || metric == Metric.YOY;
    }

    public static String unitSuffix(ReportCell cell) {
        if (cell.value() == null || "%".equals(cell.unit())) {
            return "";
        }
        return " " + cell.unit();
    }

    public static String direction(ReportCell cell) {
        if (cell.value() == null) {
            return "不可比";
        }
        int sign = cell.value().signum();
        if (sign > 0) {
            return "增长";
        }
        if (sign < 0) {
            return "下降";
        }
        return "持平";
    }

    public static String label(String key) {
        if (key == null) {
            return "";
        }
        return switch (key) {
            case "sales" -> "有效成交额";
            case "orders" -> "成交订单数";
            case "avgOrder" -> "平均每单金额";
            case "refundRate" -> "退款订单率";
            case "refundOrders" -> "退款订单数";
            case "refundBase" -> "退款订单基数";
            case "mom" -> "环比";
            case "yoy" -> "同比";
            case "previous.sales" -> "上月有效成交额";
            case "lastYear.sales" -> "去年同月有效成交额";
            default -> groupLabel(key);
        };
    }

    private static String groupLabel(String key) {
        if (key.startsWith("daily.")) {
            return "日成交额";
        }
        if (key.endsWith(".sales") || key.endsWith(".share")) {
            boolean sales = key.endsWith(".sales");
            String suffix = sales ? ".sales" : ".share";
            String body = key.substring(0, key.length() - suffix.length());
            int dot = body.indexOf('.');
            if (dot > 0) {
                body = body.substring(dot + 1);
            }
            return body + (sales ? " 成交额" : " 占比");
        }
        return key;
    }

    public static String monthTitle(YearMonth month) {
        return month.getYear() + " 年 " + month.getMonthValue() + " 月";
    }

    public static String dimensionLabel(Dimension dimension) {
        return switch (dimension) {
            case REGION -> "地区";
            case CATEGORY -> "品类";
            case CHANNEL -> "渠道";
        };
    }

    public static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    public static Set<String> numberTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null) {
            return tokens;
        }
        Matcher matcher = NUMBER.matcher(text);
        while (matcher.find()) {
            tokens.add(matcher.group());
        }
        return tokens;
    }

    public static Pattern numberPattern() {
        return NUMBER;
    }
}
