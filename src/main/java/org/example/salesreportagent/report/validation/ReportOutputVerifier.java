package org.example.salesreportagent.report.validation;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.report.model.PreparedReport;
import org.example.salesreportagent.report.render.ReportText;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 成品核验：页面里的数字必须能落到已登记的 ReportCell 上。
 * 检查漏项、值/单位/期间错绑、额外数字，以及图表内嵌数据和登记值的一致性。
 */
@Component
public class ReportOutputVerifier {
    private static final Pattern CELL = Pattern.compile(
            "(?s)(<span\\b[^>]*data-cell=\"([^\"]+)\"[^>]*>)([^<]*)</span>");
    private static final Pattern UNIT = Pattern.compile("data-unit=\"([^\"]*)\"");
    private static final Pattern PERIOD = Pattern.compile("data-period=\"([^\"]*)\"");
    private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b[^>]*>.*?</script>");
    private static final Pattern STYLE = Pattern.compile("(?is)<style\\b[^>]*>.*?</style>");
    private static final Pattern COMMENT = Pattern.compile("(?s)<!--.*?-->");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern CHART = Pattern.compile(
            "(?is)<script\\b[^>]*id=\"chart-data\"[^>]*>(.*?)</script>");

    private final ObjectMapper json;

    public ReportOutputVerifier(ObjectMapper json) {
        this.json = json;
    }

    public List<String> verify(PreparedReport data, String html, boolean tableOnly) {
        List<String> problems = new ArrayList<>();
        if (html == null || html.isBlank()) {
            problems.add("报表页面为空");
            return problems;
        }
        String visibleHtml = COMMENT.matcher(html).replaceAll(" ");
        visibleHtml = SCRIPT.matcher(visibleHtml).replaceAll(" ");
        visibleHtml = STYLE.matcher(visibleHtml).replaceAll(" ");

        Set<String> seen = new LinkedHashSet<>();
        Matcher cells = CELL.matcher(visibleHtml);
        while (cells.find()) {
            String tag = cells.group(1);
            String key = cells.group(2);
            String text = cells.group(3);
            ReportCell cell = data.cells().get(key);
            if (cell == null) {
                problems.add("页面出现未登记的指标：" + key);
                continue;
            }
            seen.add(key);
            String expected = ReportText.value(cell);
            if (!expected.equals(text)) {
                problems.add("指标 " + key + " 的显示值与登记值不一致（页面“" + text
                        + "”，应为“" + expected + "”）");
            }
            Matcher unit = UNIT.matcher(tag);
            if (!unit.find() || !Objects.equals(unit.group(1), cell.unit())) {
                problems.add("指标 " + key + " 的单位标记与登记单位不一致");
            }
            Matcher period = PERIOD.matcher(tag);
            String expectedPeriod = cell.source().start() + ".." + cell.source().end();
            if (!period.find() || !expectedPeriod.equals(period.group(1))) {
                problems.add("指标 " + key + " 的期间标记与登记来源不一致");
            }
        }
        for (String key : data.cells().keySet()) {
            if (!seen.contains(key)) {
                problems.add("页面缺少指标：" + key);
            }
        }

        String visibleText = TAG.matcher(visibleHtml).replaceAll(" ");
        Set<String> allowed = allowedNumbers(data);
        Matcher numbers = ReportText.numberPattern().matcher(visibleText);
        Set<String> extra = new LinkedHashSet<>();
        while (numbers.find()) {
            String token = numbers.group();
            if (!allowed.contains(token)) {
                extra.add(token);
            }
        }
        if (!extra.isEmpty()) {
            problems.add("页面出现未登记数字：" + String.join("、", extra));
        }
        if (!tableOnly) {
            verifyChartData(data, html, problems);
        }
        return problems;
    }

    /**
     * 允许在页面上出现的数字：登记指标值加上标题、日期、筛选项和来源说明里本来就有的数字。
     * 不在这个集合里的数字都视为额外数字。
     */
    private static Set<String> allowedNumbers(PreparedReport data) {
        Set<String> allowed = new LinkedHashSet<>();
        for (var entry : data.cells().entrySet()) {
            ReportCell cell = entry.getValue();
            allowed.addAll(ReportText.numberTokens(ReportText.value(cell)));
            allowed.addAll(ReportText.numberTokens(ReportText.label(entry.getKey())));
            allowed.addAll(ReportText.numberTokens(entry.getKey()));
            if (cell.source() != null) {
                allowed.addAll(ReportText.numberTokens(cell.source().start().toString()));
                allowed.addAll(ReportText.numberTokens(cell.source().end().toString()));
                allowed.addAll(ReportText.numberTokens(cell.source().rule()));
                for (String field : cell.source().fields()) {
                    allowed.addAll(ReportText.numberTokens(field));
                }
                for (var condition : cell.source().conditions().entrySet()) {
                    allowed.addAll(ReportText.numberTokens(condition.getKey()));
                    allowed.addAll(ReportText.numberTokens(condition.getValue()));
                }
            }
        }
        for (var day : data.trend()) {
            allowed.addAll(ReportText.numberTokens(day.date().toString()));
        }
        for (var group : data.groups()) {
            allowed.addAll(ReportText.numberTokens(group.label()));
        }
        allowed.addAll(ReportText.numberTokens(data.month().toString()));
        allowed.addAll(ReportText.numberTokens(ReportText.monthTitle(data.month())));
        for (String value : data.filters().values()) {
            allowed.addAll(ReportText.numberTokens(value));
        }
        return allowed;
    }

    private void verifyChartData(PreparedReport data, String html, List<String> problems) {
        Matcher matcher = CHART.matcher(html);
        if (!matcher.find()) {
            if (data.spec().chart() != ReportSpec.Chart.NONE
                    && (!data.trend().isEmpty() || !data.groups().isEmpty())) {
                problems.add("页面缺少图表数据");
            }
            return;
        }
        JsonNode root;
        try {
            root = json.readTree(matcher.group(1));
        } catch (RuntimeException e) {
            problems.add("图表数据不是合法 JSON");
            return;
        }
        JsonNode trend = root == null ? null : root.get("trend");
        JsonNode groups = root == null ? null : root.get("groups");
        if (trend == null || !trend.isArray()) {
            problems.add("图表数据缺少 trend");
        } else {
            if (trend.size() != data.trend().size()) {
                problems.add("图表趋势数据与登记的日趋势数量不一致");
            }
            int count = Math.min(trend.size(), data.trend().size());
            for (int i = 0; i < count; i++) {
                var expected = data.trend().get(i);
                JsonNode item = trend.get(i);
                if (!matchesText(item, "key", expected.salesKey())
                        || !matchesText(item, "date", expected.date().toString())) {
                    problems.add("图表趋势点与登记指标不一致：" + expected.salesKey());
                }
                checkValue(problems, "图表趋势点 " + expected.salesKey(),
                        item == null ? null : item.get("value"), data.cells().get(expected.salesKey()));
            }
        }
        if (groups == null || !groups.isArray()) {
            problems.add("图表数据缺少 groups");
        } else {
            if (groups.size() != data.groups().size()) {
                problems.add("图表分组数据与登记的分组数量不一致");
            }
            int count = Math.min(groups.size(), data.groups().size());
            for (int i = 0; i < count; i++) {
                var expected = data.groups().get(i);
                JsonNode item = groups.get(i);
                if (!matchesText(item, "salesKey", expected.salesKey())
                        || !matchesText(item, "shareKey", expected.shareKey())) {
                    problems.add("图表分组与登记指标不一致：" + expected.label());
                }
                checkValue(problems, "图表分组成交额 " + expected.salesKey(),
                        item == null ? null : item.get("sales"), data.cells().get(expected.salesKey()));
                checkValue(problems, "图表分组占比 " + expected.shareKey(),
                        item == null ? null : item.get("share"), data.cells().get(expected.shareKey()));
            }
        }
    }

    private static boolean matchesText(JsonNode item, String field, String expected) {
        if (item == null) {
            return false;
        }
        JsonNode node = item.get(field);
        return node != null && node.isString() && expected.equals(node.asText());
    }

    private static void checkValue(List<String> problems, String label, JsonNode node, ReportCell cell) {
        if (cell == null) {
            problems.add(label + " 没有登记值");
            return;
        }
        if (node == null || node.isNull()) {
            if (cell.value() != null) {
                problems.add(label + " 的图表值为空，登记值不为空");
            }
            return;
        }
        if (!node.isNumber()) {
            problems.add(label + " 的图表值不是数字");
            return;
        }
        if (cell.value() == null || node.decimalValue().compareTo(cell.value()) != 0) {
            problems.add(label + " 的图表值与登记值不一致");
        }
    }
}
