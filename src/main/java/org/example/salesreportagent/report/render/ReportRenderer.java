package org.example.salesreportagent.report.render;

import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.report.model.PreparedReport;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 生成单文件离线 HTML。样式、图表脚本、数据和页面全部内嵌，不请求外部资源。
 * 每个业务数字都由 cell 标识渲染，摘要、表格、图表和来源附录共用同一批数字。
 */
@Component
public class ReportRenderer {
    private static final String CSS = """
            *{box-sizing:border-box}
            body{margin:0;background:#f4f6f9;color:#18202c;
              font:15px/1.7 -apple-system,"Segoe UI","Microsoft YaHei",sans-serif}
            .report{max-width:1040px;margin:0 auto;padding:34px 30px 56px;background:#fff}
            header{padding-bottom:16px;border-bottom:2px solid #18202c}
            .eyebrow{margin:0;color:#6b788c;font-size:12px;letter-spacing:.14em}
            h1{margin:6px 0;font-size:28px;letter-spacing:-.02em}
            .meta{margin:0;color:#6b788c;font-size:13px}
            h2{margin:28px 0 12px;font-size:18px;padding-left:10px;border-left:3px solid #2f6bff}
            table.data{width:100%;border-collapse:collapse;font-size:13.5px;border:1px solid #e3e8ef}
            table.data th,table.data td{padding:8px 11px;border-bottom:1px solid #e3e8ef;text-align:left;
              vertical-align:top}
            table.data th{background:#f6f8fb;color:#3c4657;font-weight:600;white-space:nowrap}
            table.data td:has(.num){text-align:right;font-variant-numeric:tabular-nums}
            .num{font-variant-numeric:tabular-nums;border-bottom:1px dotted #b8c3d4}
            .unit{color:#6b788c;font-size:12.5px}
            .chart{width:100%;height:320px;margin:8px 0 14px}
            .hint{color:#6b788c;font-size:12.5px}
            details{margin-top:8px}
            summary{cursor:pointer;color:#2f6bff;font-size:13px}
            .chart-fallback{color:#6b788c;font-size:13px}
            footer{margin-top:34px;padding-top:14px;border-top:1px solid #e3e8ef;color:#8a95a8;font-size:12px}
            """;

    private static final String ECHARTS = loadEcharts();

    private final ObjectMapper json;

    public ReportRenderer(ObjectMapper json) {
        this.json = json;
    }

    private static String loadEcharts() {
        try (InputStream input = new ClassPathResource("static/echarts.min.js").getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("缺少离线图表脚本 static/echarts.min.js", e);
        }
    }

    public String renderHtml(PreparedReport data) {
        StringBuilder html = new StringBuilder(1_100_000);
        appendHeader(html, data, "销售月报");
        Set<ReportSpec.Section> sections = new LinkedHashSet<>(data.spec().sections());
        if (sections.contains(ReportSpec.Section.SUMMARY)) {
            appendSummary(html, data);
        }
        if (sections.contains(ReportSpec.Section.METRICS)) {
            appendMetrics(html, data);
        }
        if (sections.contains(ReportSpec.Section.TREND)) {
            appendTrend(html, data);
        }
        if (sections.contains(ReportSpec.Section.BREAKDOWN)) {
            appendBreakdown(html, data);
        }
        if (sections.contains(ReportSpec.Section.SOURCES)) {
            appendSources(html, data);
        }
        appendScripts(html, data, sections);
        html.append("<footer>本页数字由 Java 按 sales-v1 口径计算并核验，来源为冻结快照；"
                + "图表脚本已内嵌，断网也能打开。</footer></main></body></html>");
        return html.toString();
    }

    /** 模型不可用时的纯数据表：不含叙述、图表和外部资源。 */
    public String renderTable(PreparedReport data) {
        StringBuilder html = new StringBuilder(64_000);
        appendHeader(html, data, "数据表");
        html.append("<section id=\"table\"><h2>数据表</h2><table class=\"data\"><thead><tr>"
                + "<th>指标</th><th>数值</th><th>期间</th></tr></thead><tbody>");
        for (String key : orderedKeys(data)) {
            ReportCell cell = data.cells().get(key);
            if (cell == null) {
                continue;
            }
            html.append("<tr><td>").append(ReportText.escape(ReportText.label(key))).append("</td><td>")
                    .append(displayCell(data, key)).append("</td><td>")
                    .append(cell.source().start()).append(" 至 ").append(cell.source().end())
                    .append("</td></tr>");
        }
        html.append("</tbody></table></section>")
                .append("<footer>本页为纯数据表，未包含文字解读和图表。</footer></main></body></html>");
        return html.toString();
    }

    private static void appendHeader(StringBuilder html, PreparedReport data, String kind) {
        String title = ReportText.monthTitle(data.month());
        html.append("<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
                .append("<title>").append(ReportText.escape(title)).append(" ").append(kind).append("</title>")
                .append("<style>").append(CSS).append("</style></head><body><main class=\"report\"><header>")
                .append("<p class=\"eyebrow\">月度销售报表</p><h1>").append(ReportText.escape(title))
                .append("</h1><p class=\"meta\">冻结快照 ｜ 口径 sales-v1 ｜ ")
                .append(ReportText.escape(filterText(data.filters())))
                .append(" ｜ Java 计算，未经模型改写</p></header>");
    }

    private static void appendSummary(StringBuilder html, PreparedReport data) {
        html.append("<section id=\"summary\"><h2>本月摘要</h2><p>本月有效成交额 ")
                .append(cellHtml(data, "sales"))
                .append("，环比").append(rateText(data, "mom"))
                .append("，同比").append(rateText(data, "yoy"))
                .append("；成交订单数 ").append(cellHtml(data, "orders"))
                .append("，平均每单金额 ").append(cellHtml(data, "avgOrder"))
                .append("，退款订单率 ").append(cellHtml(data, "refundRate"))
                .append("。</p>");
        if (!data.groups().isEmpty()) {
            var top = data.groups().getFirst();
            html.append("<p>成交额最高的分组是 <strong>").append(ReportText.escape(top.label()))
                    .append("</strong>，成交额 ").append(cellHtml(data, top.salesKey()))
                    .append("，占比 ").append(cellHtml(data, top.shareKey())).append("。</p>");
        }
        html.append("</section>");
    }

    private static void appendMetrics(StringBuilder html, PreparedReport data) {
        html.append("<section id=\"metrics\"><h2>核心指标</h2><table class=\"data\"><thead><tr>"
                + "<th>指标</th><th>数值</th></tr></thead><tbody>");
        for (String key : data.summaryKeys()) {
            if (!data.cells().containsKey(key)) {
                continue;
            }
            html.append("<tr><td>").append(ReportText.escape(ReportText.label(key))).append("</td><td>")
                    .append(displayCell(data, key)).append("</td></tr>");
        }
        html.append("</tbody></table></section>");
    }

    private static void appendTrend(StringBuilder html, PreparedReport data) {
        html.append("<section id=\"trend\"><h2>日成交额趋势</h2>");
        if (data.trend().isEmpty()) {
            html.append("<p class=\"chart-fallback\">本方案未包含日趋势。</p>");
        } else if (data.spec().chart() != ReportSpec.Chart.NONE) {
            html.append("<div id=\"trend-chart\" class=\"chart\" role=\"img\" "
                    + "aria-label=\"日成交额趋势\"></div>");
        } else {
            html.append("<p class=\"chart-fallback\">图表已关闭；逐日数值见下方数据来源表。</p>");
        }
        html.append("</section>");
    }

    private static void appendBreakdown(StringBuilder html, PreparedReport data) {
        Dimension dimension = data.spec().groupBy();
        String heading = dimension == null ? "分组结构" : ReportText.dimensionLabel(dimension) + "结构";
        html.append("<section id=\"breakdown\"><h2>").append(ReportText.escape(heading)).append("</h2>");
        if (data.groups().isEmpty()) {
            html.append("<p class=\"chart-fallback\">本方案未包含分组数据。</p></section>");
            return;
        }
        if (data.spec().chart() != ReportSpec.Chart.NONE) {
            html.append("<div id=\"group-chart\" class=\"chart\" role=\"img\" "
                    + "aria-label=\"分组成交额\"></div>");
        }
        html.append("<table class=\"data\"><thead><tr><th>分组</th><th>成交额</th><th>占比</th>")
                .append("</tr></thead><tbody>");
        for (var group : data.groups()) {
            html.append("<tr><td>").append(ReportText.escape(group.label())).append("</td><td>")
                    .append(cellHtml(data, group.salesKey())).append("</td><td>")
                    .append(cellHtml(data, group.shareKey())).append("</td></tr>");
        }
        html.append("</tbody></table></section>");
    }

    private static void appendSources(StringBuilder html, PreparedReport data) {
        html.append("<section id=\"sources\"><h2>数据来源与口径</h2>")
                .append("<p class=\"hint\">数字取自冻结快照，按 sales-v1 口径计算；相同的 data-cell 标识"
                        + "在摘要、表格和图表中复用同一份结果。</p>")
                .append("<details><summary>展开查看每个数字的来源</summary>")
                .append("<table class=\"data\"><thead><tr><th>指标</th><th>数值</th><th>期间</th>"
                        + "<th>字段、条件与规则</th></tr></thead><tbody>");
        for (String key : orderedKeys(data)) {
            ReportCell cell = data.cells().get(key);
            if (cell == null) {
                continue;
            }
            html.append("<tr><td>").append(ReportText.escape(ReportText.label(key))).append("</td><td>")
                    .append(displayCell(data, key)).append("</td><td>")
                    .append(cell.source().start()).append(" 至 ").append(cell.source().end())
                    .append("</td><td>").append(ReportText.escape(sourceText(cell))).append("</td></tr>");
        }
        html.append("</tbody></table></details></section>");
    }

    private void appendScripts(StringBuilder html, PreparedReport data,
                               Set<ReportSpec.Section> sections) {
        String chartData = chartData(data);
        html.append("<script id=\"chart-data\" type=\"application/json\">")
                .append(chartData.replace("<", "\\u003c"))
                .append("</script>");
        boolean trendChart = sections.contains(ReportSpec.Section.TREND)
                && data.spec().chart() != ReportSpec.Chart.NONE && !data.trend().isEmpty();
        boolean groupChart = sections.contains(ReportSpec.Section.BREAKDOWN)
                && data.spec().chart() != ReportSpec.Chart.NONE && !data.groups().isEmpty();
        if (trendChart || groupChart) {
            html.append("<script>").append(ECHARTS).append("</script>");
            html.append("<script>").append(initScript(data.spec().chart(), trendChart, groupChart))
                    .append("</script>");
        }
    }

    private String chartData(PreparedReport data) {
        List<Map<String, Object>> trend = new ArrayList<>();
        for (var day : data.trend()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", day.date().toString());
            item.put("key", day.salesKey());
            item.put("value", valueOf(data, day.salesKey()));
            trend.add(item);
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        for (var group : data.groups()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("label", group.label());
            item.put("salesKey", group.salesKey());
            item.put("sales", valueOf(data, group.salesKey()));
            item.put("shareKey", group.shareKey());
            item.put("share", valueOf(data, group.shareKey()));
            groups.add(item);
        }
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("trend", trend);
        root.put("groups", groups);
        return json.writeValueAsString(root);
    }

    private static Object valueOf(PreparedReport data, String key) {
        ReportCell cell = data.cells().get(key);
        return cell == null ? null : cell.value();
    }

    private static String initScript(ReportSpec.Chart chart, boolean trendChart, boolean groupChart) {
        String type = chart == ReportSpec.Chart.BAR ? "bar" : "line";
        StringBuilder js = new StringBuilder();
        js.append("(function(){var raw=JSON.parse(document.getElementById('chart-data').textContent);");
        js.append("function draw(id,option){var el=document.getElementById(id);"
                + "if(el&&window.echarts){echarts.init(el,null,{renderer:'svg'}).setOption(option);}}");
        if (trendChart) {
            js.append("draw('trend-chart',{animation:false,tooltip:{trigger:'axis'},"
                    + "grid:{left:72,right:24,top:24,bottom:40},"
                    + "xAxis:{type:'category',data:raw.trend.map(function(x){return x.date;})},"
                    + "yAxis:{type:'value'},series:[{type:'").append(type)
                    .append("',name:'日成交额',data:raw.trend.map(function(x){return x.value;})}]});");
        }
        if (groupChart) {
            js.append("draw('group-chart',{animation:false,tooltip:{trigger:'axis'},"
                    + "grid:{left:72,right:24,top:24,bottom:40},"
                    + "xAxis:{type:'category',data:raw.groups.map(function(x){return x.label;})},"
                    + "yAxis:{type:'value'},series:[{type:'bar',name:'成交额',"
                    + "data:raw.groups.map(function(x){return x.sales;})}]});");
        }
        js.append("})();");
        return js.toString();
    }

    private static String cellHtml(PreparedReport data, String key) {
        ReportCell cell = data.cells().get(key);
        if (cell == null) {
            return "";
        }
        String period = cell.source().start() + ".." + cell.source().end();
        return "<span class=\"num\" data-cell=\"" + ReportText.escape(key) + "\" data-unit=\""
                + ReportText.escape(cell.unit()) + "\" data-period=\"" + period + "\">"
                + ReportText.escape(ReportText.value(cell)) + "</span>"
                + (ReportText.unitSuffix(cell).isEmpty() ? ""
                : "<span class=\"unit\">" + ReportText.escape(ReportText.unitSuffix(cell)) + "</span>");
    }

    private static String displayCell(PreparedReport data, String key) {
        ReportCell cell = data.cells().get(key);
        if (cell == null) {
            return "";
        }
        if (ReportText.signedRate(cell.metric())) {
            return ReportText.escape(ReportText.direction(cell)) + " " + cellHtml(data, key);
        }
        return cellHtml(data, key);
    }

    private static String rateText(PreparedReport data, String key) {
        ReportCell cell = data.cells().get(key);
        if (cell == null) {
            return "—";
        }
        return ReportText.escape(ReportText.direction(cell)) + " " + cellHtml(data, key);
    }

    private static String filterText(Map<Dimension, String> filters) {
        if (filters.isEmpty()) {
            return "全部渠道、品类与地区";
        }
        List<String> parts = new ArrayList<>();
        filters.forEach((dimension, value) -> parts.add(
                ReportText.dimensionLabel(dimension) + " = " + value));
        return "筛选：" + String.join("、", parts);
    }

    private static String sourceText(ReportCell cell) {
        var source = cell.source();
        String fields = String.join(", ", source.fields());
        String conditions = source.conditions().isEmpty() ? "无额外筛选条件"
                : String.join("；", source.conditions().entrySet().stream()
                .map(e -> e.getKey() + "=" + e.getValue()).toList());
        return "字段：" + fields + "；条件：" + conditions + "；规则：" + source.rule();
    }

    private static List<String> orderedKeys(PreparedReport data) {
        Set<String> keys = new LinkedHashSet<>();
        keys.addAll(data.summaryKeys());
        for (String key : List.of("previous.sales", "lastYear.sales", "refundOrders", "refundBase")) {
            if (data.cells().containsKey(key)) {
                keys.add(key);
            }
        }
        for (var group : data.groups()) {
            keys.add(group.salesKey());
            keys.add(group.shareKey());
        }
        for (var day : data.trend()) {
            keys.add(day.salesKey());
        }
        List<String> rest = new ArrayList<>(data.cells().keySet());
        rest.removeAll(keys);
        rest.sort(String::compareTo);
        keys.addAll(rest);
        keys.removeIf(key -> !data.cells().containsKey(key));
        return new ArrayList<>(keys);
    }
}
