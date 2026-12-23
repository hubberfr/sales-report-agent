package org.example.salesreportagent.acceptance;

import org.example.salesreportagent.domain.DatasetSnapshot;
import org.example.salesreportagent.domain.ReportCell;
import org.example.salesreportagent.domain.ReportSpec.Dimension;
import org.example.salesreportagent.domain.SalesOrder;
import org.example.salesreportagent.dataset.CsvOrderParser;
import org.example.salesreportagent.metric.MetricService;
import org.example.salesreportagent.dataset.persistence.OrderSnapshotStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.web.server.ResponseStatusException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 任务 M1-04「准备订单样本与独立验收用例」的验收测试。
 *
 * <p>判定原则：预期值来自本类独立的 BigDecimal 汇总（不使用 MetricService 的聚合代码），
 * 并与 README 中可手算的固定答案互相校验，避免测试与实现重复同一个错误。
 *
 * <p>覆盖：标准样本 4,216 个唯一订单号；全渠道与 APP 的 2026-11、2026-10、2025-11 指标；
 * T1 周窗口答案；重复单、错误金额、零基数、缺同期、仅退款五类边界样本。
 * 边界样本文件位于 {@code src/test/resources/acceptance/}。
 */
class OrderSampleAcceptanceTests {

    private static final Path STANDARD_SAMPLE = Path.of("docker/mysql/orders.csv");
    private static final Path EDGE_SAMPLES = Path.of("src/test/resources/acceptance");
    private static final Path EXCEL_SAMPLE = EDGE_SAMPLES.resolve("orders.xlsx");
    private static final YearMonth NOV = YearMonth.of(2026, 11);
    private static final YearMonth OCT = YearMonth.of(2026, 10);
    private static final YearMonth LAST_NOV = YearMonth.of(2025, 11);
    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final CsvOrderParser parser = new CsvOrderParser();
    private final OrderSnapshotStore store = mock(OrderSnapshotStore.class);
    private final MetricService service = new MetricService(store);

    // ---------------------------------------------------------------- 标准样本

    @Test
    void task511StandardSampleHas4216UniqueOrdersAndExpectedDistribution() throws Exception {
        var parsed = parseStandardSample();
        assertEquals(4216, parsed.count(), "① 标准样本应为 4,216 条订单");
        assertEquals(4216, parsed.orders().size());
        assertEquals(4216, parsed.orders().stream().map(SalesOrder::orderId).distinct().count(),
                "② 订单号全表唯一，不能有重复单");
        assertEquals(7, parsed.mapping().size(), "标准样本七个标准列均应识别");
        assertTrue(parsed.issues().isEmpty(), () -> "样本不应有列映射问题：" + parsed.issues());
        assertTrue(parsed.blankDimensions().isEmpty(), "标准样本的可选维度不应有空值");

        var orders = parsed.orders();
        assertTrue(orders.stream().allMatch(o -> o.orderId().matches("SO\\d{12}")),
                "订单号格式应为 SO + yyyyMMdd + 4 位序号，按文本保留");
        assertEquals(LocalDate.of(2025, 11, 1), orders.stream().map(SalesOrder::orderDate).min(LocalDate::compareTo).orElseThrow());
        assertEquals(LocalDate.of(2026, 11, 30), orders.stream().map(SalesOrder::orderDate).max(LocalDate::compareTo).orElseThrow());
        assertTrue(orders.stream().allMatch(o -> o.amount().signum() >= 0), "金额必须非负");

        Map<YearMonth, Long> byMonth = orders.stream().collect(Collectors.groupingBy(
                o -> YearMonth.from(o.orderDate()), TreeMap::new, Collectors.counting()));
        assertEquals(Map.of(LAST_NOV, 1018L, YearMonth.of(2026, 9), 972L, OCT, 1073L, NOV, 1153L), byMonth,
                "③ 日期范围与月份分布：2025-11、2026-09、2026-10、2026-11 四个月");

        Map<SalesOrder.Status, Long> byStatus = orders.stream().collect(Collectors.groupingBy(
                SalesOrder::status, () -> new EnumMap<>(SalesOrder.Status.class), Collectors.counting()));
        assertEquals(Map.of(SalesOrder.Status.PAID, 2909L, SalesOrder.Status.SHIPPED, 772L,
                SalesOrder.Status.REFUNDED, 314L, SalesOrder.Status.CANCELLED, 221L), byStatus,
                "④ 状态分布：paid 2909 / shipped 772 / refunded 314 / cancelled 221");

        assertEquals(Map.of("APP", 2332L, "小程序", 1056L, "网页", 828L), countBy(orders, SalesOrder::channel));
        assertEquals(Map.of("手机数码", 1143L, "家用电器", 900L, "服饰鞋包", 863L, "美妆个护", 730L, "食品生鲜", 580L),
                countBy(orders, SalesOrder::category));
        assertEquals(Map.of("华东", 1412L, "华南", 1128L, "华北", 949L, "西部", 727L), countBy(orders, SalesOrder::region));

        for (LocalDate day = NOV.atDay(1); !day.isAfter(NOV.atEndOfMonth()); day = day.plusDays(1)) {
            LocalDate current = day;
            assertTrue(orders.stream().anyMatch(o -> o.orderDate().equals(current)), "2026-11 应覆盖 " + current);
        }
    }

    @Test
    void allChannelNovemberMatchesIndependentOracleAndHandCalculatedAnswers() throws Exception {
        var orders = parseStandardSample().orders();
        againstReadmeTable();
        when(store.read(dataset("region", "category", "channel"))).thenReturn(orders);

        var preview = service.preview(dataset("region", "category", "channel"), NOV, Map.of(), true);
        assertTrue(preview.missingDays().isEmpty(), "样本覆盖 2026-11 全部 30 天，不应有缺日");
        var cells = preview.cells();

        Summary nov = sum(orders, NOV, null);
        Summary oct = sum(orders, OCT, null);
        Summary lastNov = sum(orders, LAST_NOV, null);

        assertCell(cells, "sales", nov.sales());
        assertCell(cells, "orders", BigDecimal.valueOf(nov.orders()));
        assertCell(cells, "avgOrder", nov.avgOrder());
        assertCell(cells, "refundOrders", BigDecimal.valueOf(nov.refunded()));
        assertCell(cells, "refundBase", BigDecimal.valueOf(nov.orders() + nov.refunded()));
        assertCell(cells, "refundRate", nov.refundRate());
        assertCell(cells, "mom", growth(nov.sales(), oct.sales()));
        assertCell(cells, "yoy", growth(nov.sales(), lastNov.sales()));

        // 与 README「独立核对样本」表的固定答案对照（可手算，不依赖程序输出）
        assertEquals(new BigDecimal("1486980.00"), nov.sales());
        assertEquals(1005, nov.orders());
        assertEquals(new BigDecimal("1479.58"), cells.get("avgOrder").value());
        assertEquals(new BigDecimal("8.14"), cells.get("refundRate").value());
        assertEquals(new BigDecimal("25.80"), cells.get("mom").value());
        assertEquals(new BigDecimal("22.15"), cells.get("yoy").value());

        // 品类金额与占比同样用独立汇总核对
        Map<String, BigDecimal> categorySales = orders.stream()
                .filter(o -> YearMonth.from(o.orderDate()).equals(NOV) && o.isSale())
                .collect(Collectors.groupingBy(SalesOrder::category, TreeMap::new,
                        Collectors.reducing(new BigDecimal("0.00"), SalesOrder::amount, BigDecimal::add)));
        assertEquals(5, categorySales.size());
        for (var entry : categorySales.entrySet()) {
            String prefix = "category." + entry.getKey();
            assertCell(cells, prefix + ".sales", entry.getValue());
            assertCell(cells, prefix + ".share", share(entry.getValue(), nov.sales()));
        }
        assertCell(cells, "category.手机数码.sales", new BigDecimal("880160.00"));
        assertCell(cells, "category.手机数码.share", new BigDecimal("59.19"));
        assertEquals(10, cells.keySet().stream().filter(k -> k.startsWith("category.")).count());

        // 日趋势：30 个数据点，逐日和等于月成交额
        var daily = cells.entrySet().stream().filter(e -> e.getKey().startsWith("daily.")).toList();
        assertEquals(30, daily.size());
        assertEquals(nov.sales(), daily.stream().map(e -> e.getValue().value())
                .reduce(new BigDecimal("0.00"), BigDecimal::add));
        for (int day = 1; day <= 30; day++) {
            LocalDate date = NOV.atDay(day);
            assertCell(cells, "daily." + date, sumBetween(orders, date, date, null).sales());
        }
    }

    @Test
    void appChannelNovemberMatchesIndependentOracle() throws Exception {
        var orders = parseStandardSample().orders();
        when(store.read(dataset("channel", "category"))).thenReturn(orders);

        var context = dataset("channel", "category");
        var preview = service.preview(context, NOV, Map.of(Dimension.CHANNEL, "APP"), true);
        var cells = preview.cells();

        Summary appNov = sum(orders, NOV, "APP");
        Summary appOct = sum(orders, OCT, "APP");
        Summary appLastNov = sum(orders, LAST_NOV, "APP");

        assertCell(cells, "sales", appNov.sales());
        assertCell(cells, "orders", BigDecimal.valueOf(appNov.orders()));
        assertCell(cells, "avgOrder", appNov.avgOrder());
        assertCell(cells, "refundOrders", BigDecimal.valueOf(appNov.refunded()));
        assertCell(cells, "refundBase", BigDecimal.valueOf(appNov.orders() + appNov.refunded()));
        assertCell(cells, "refundRate", appNov.refundRate());
        assertCell(cells, "previous.sales", appOct.sales());
        assertCell(cells, "lastYear.sales", appLastNov.sales());
        assertCell(cells, "mom", growth(appNov.sales(), appOct.sales()));
        assertCell(cells, "yoy", growth(appNov.sales(), appLastNov.sales()));

        // 固定手算答案（README 独立核对表 + 任务 M2-08 预期）
        assertEquals(new BigDecimal("822827.00"), appNov.sales());
        assertEquals(new BigDecimal("648412.00"), cells.get("previous.sales").value());
        assertEquals(new BigDecimal("631655.00"), cells.get("lastYear.sales").value());
        assertEquals(551, appNov.orders());
        assertEquals(new BigDecimal("1493.33"), cells.get("avgOrder").value());
        assertEquals(new BigDecimal("7.71"), cells.get("refundRate").value());
        assertEquals(new BigDecimal("26.90"), cells.get("mom").value());
        assertEquals(new BigDecimal("30.27"), cells.get("yoy").value());

        // 每个数字都能追溯：筛选条件一致、快照 id 一致、比例绑定原值
        for (ReportCell cell : cells.values()) {
            assertEquals("APP", cell.source().conditions().get("channel"));
            assertEquals(41L, cell.source().datasetId());
        }
        assertEquals(List.of("sales", "previous.sales"), cells.get("mom").inputKeys());
        assertEquals(List.of("sales", "lastYear.sales"), cells.get("yoy").inputKeys());
        assertEquals(List.of("sales", "orders"), cells.get("avgOrder").inputKeys());
        assertEquals(List.of("refundOrders", "refundBase"), cells.get("refundRate").inputKeys());
        assertEquals(List.of("category.手机数码.sales", "sales"), cells.get("category.手机数码.share").inputKeys());
        assertEquals(LocalDate.of(2026, 10, 1), cells.get("previous.sales").source().start());
        assertEquals(LocalDate.of(2026, 10, 31), cells.get("previous.sales").source().end());
        assertEquals(LocalDate.of(2025, 11, 1), cells.get("lastYear.sales").source().start());
        assertEquals(LocalDate.of(2025, 11, 30), cells.get("lastYear.sales").source().end());
    }

    @Test
    void acceptanceScenarioT1WeeklyWindowAnswersAreStableInSample() throws Exception {
        // T1：样本等价转存后选 2026-11-09 至 2026-11-15，七天齐全，
        // 有效成交额 394,866.00 元，对上上周（11-02 至 11-08）环比 +31.98%。
        var orders = parseStandardSample().orders();
        LocalDate weekStart = LocalDate.of(2026, 11, 9);
        LocalDate weekEnd = LocalDate.of(2026, 11, 15);
        Summary week = sumBetween(orders, weekStart, weekEnd, null);
        Summary previousWeek = sumBetween(orders, weekStart.minusWeeks(1), weekEnd.minusWeeks(1), null);

        assertEquals(7, orders.stream()
                .filter(o -> !o.orderDate().isBefore(weekStart) && !o.orderDate().isAfter(weekEnd))
                .map(SalesOrder::orderDate).distinct().count(), "T1 窗口应覆盖完整 7 天");
        assertEquals(new BigDecimal("394866.00"), week.sales());
        assertEquals(263, week.orders());
        assertEquals(new BigDecimal("299177.00"), previousWeek.sales());
        assertEquals(new BigDecimal("31.98"), growth(week.sales(), previousWeek.sales()));

        // 同一窗口去掉 11-12 当天全部记录后，七天不再齐全，用于验证缺日提醒。
        List<SalesOrder> missingOneDay = orders.stream()
                .filter(o -> !o.orderDate().equals(LocalDate.of(2026, 11, 12))).toList();
        assertEquals(6, missingOneDay.stream()
                .filter(o -> !o.orderDate().isBefore(weekStart) && !o.orderDate().isAfter(weekEnd))
                .map(SalesOrder::orderDate).distinct().count());
    }

    @Test
    void removingLastYearOnlyDropsYoyWhileMomStaysAvailable() throws Exception {
        // T4：全渠道 2026-11 环比 +25.80%、同比 +22.15%；移除 2025-11 后仅同比不可比。
        var orders = parseStandardSample().orders();
        var context = dataset("region", "category", "channel");
        when(store.read(context)).thenReturn(orders);
        var full = service.preview(context, NOV, Map.of(), true).cells();
        assertCell(full, "mom", new BigDecimal("25.80"));
        assertCell(full, "yoy", new BigDecimal("22.15"));

        var withoutLastYear = orders.stream()
                .filter(o -> !YearMonth.from(o.orderDate()).equals(LAST_NOV)).toList();
        when(store.read(context)).thenReturn(withoutLastYear);
        var preview = service.preview(context, NOV, Map.of(), true);
        assertTrue(preview.missingDays().isEmpty(), "2026-11 本期仍完整覆盖");
        var cells = preview.cells();
        assertCell(cells, "sales", new BigDecimal("1486980.00"));
        assertCell(cells, "previous.sales", new BigDecimal("1182046.00"));
        assertCell(cells, "mom", new BigDecimal("25.80"));
        assertNull(cells.get("lastYear.sales").value());
        assertEquals("对比期无记录", cells.get("lastYear.sales").source().rule());
        assertNull(cells.get("yoy").value());
        assertEquals("对比期无记录", cells.get("yoy").source().rule());
    }

    @Test
    void missingPeriodAndMissingDayFollowSeparateCoverageRules() throws Exception {
        var orders = parseStandardSample().orders();
        var context = dataset("region", "category", "channel");
        when(store.read(context)).thenReturn(orders);

        // 2026-09 整月有数据，但上月 2026-08 与去年同月均无记录：环比、同比均不可比。
        var september = service.preview(context, YearMonth.of(2026, 9), Map.of(), true);
        assertTrue(september.missingDays().isEmpty(), "2026-09 本身 30 天齐全");
        assertCell(september.cells(), "sales", new BigDecimal("1147856.00"));
        assertCell(september.cells(), "orders", new BigDecimal("828"));
        assertNull(september.cells().get("previous.sales").value());
        assertEquals("对比期无记录", september.cells().get("previous.sales").source().rule());
        assertNull(september.cells().get("mom").value());
        assertNull(september.cells().get("lastYear.sales").value());
        assertNull(september.cells().get("yoy").value());

        // 删去 2026-11-12 当日全部记录：缺日未确认时暂停环比，确认后按剩余记录重算。
        var missingDay = orders.stream()
                .filter(o -> !o.orderDate().equals(LocalDate.of(2026, 11, 12))).toList();
        when(store.read(context)).thenReturn(missingDay);
        var unconfirmed = service.preview(context, NOV, Map.of(), false);
        assertEquals(List.of(LocalDate.of(2026, 11, 12)), unconfirmed.missingDays());
        assertNull(unconfirmed.cells().get("mom").value());
        assertEquals("本期覆盖未确认", unconfirmed.cells().get("mom").source().rule());
        assertNull(unconfirmed.cells().get("daily.2026-11-12").value());
        assertEquals("该日缺少源记录", unconfirmed.cells().get("daily.2026-11-12").source().rule());

        var confirmed = service.preview(context, NOV, Map.of(), true);
        BigDecimal remaining = sumBetween(missingDay, NOV.atDay(1), NOV.atEndOfMonth(), null).sales();
        assertCell(confirmed.cells(), "sales", remaining);
        assertCell(confirmed.cells(), "mom", growth(remaining, new BigDecimal("1182046.00")));
        assertCell(confirmed.cells(), "daily.2026-11-12", new BigDecimal("0.00"));
    }

    @Test
    void categoryRankingAndSharesForNovemberMatchHandCalculatedAnswers() throws Exception {
        var orders = parseStandardSample().orders();
        var context = dataset("category", "channel");
        when(store.read(context)).thenReturn(orders);
        var cells = service.preview(context, NOV, Map.of(), true).cells();

        Map<String, BigDecimal> salesByCategory = orders.stream()
                .filter(o -> YearMonth.from(o.orderDate()).equals(NOV) && o.isSale())
                .collect(Collectors.groupingBy(SalesOrder::category, TreeMap::new,
                        Collectors.reducing(new BigDecimal("0.00"), SalesOrder::amount, BigDecimal::add)));
        List<String> ranked = salesByCategory.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).toList();
        assertEquals(List.of("手机数码", "家用电器", "服饰鞋包", "美妆个护", "食品生鲜"), ranked,
                "2026-11 品类成交额排名（降序，同额按名称码点升序）");

        record Hand(String name, String sales, String share) {}
        List<Hand> hand = List.of(
                new Hand("手机数码", "880160.00", "59.19"),
                new Hand("家用电器", "455025.00", "30.60"),
                new Hand("服饰鞋包", "95758.00", "6.44"),
                new Hand("美妆个护", "44243.00", "2.98"),
                new Hand("食品生鲜", "11794.00", "0.79"));
        BigDecimal totalSales = new BigDecimal("1486980.00");
        BigDecimal salesSum = new BigDecimal("0.00");
        BigDecimal shareSum = new BigDecimal("0.00");
        for (Hand item : hand) {
            BigDecimal expectedSales = new BigDecimal(item.sales());
            BigDecimal expectedShare = share(expectedSales, totalSales);
            assertEquals(expectedShare, new BigDecimal(item.share()), item.name() + " 手算占比");
            assertEquals(expectedSales, salesByCategory.get(item.name()), item.name() + " 独立汇总金额");
            assertCell(cells, "category." + item.name() + ".sales", expectedSales);
            assertCell(cells, "category." + item.name() + ".share", expectedShare);
            salesSum = salesSum.add(expectedSales);
            shareSum = shareSum.add(expectedShare);
        }
        assertCell(cells, "sales", totalSales);
        assertEquals(totalSales, salesSum, "五个品类金额合计应等于全渠道成交额");
        assertEquals(new BigDecimal("100.00"), shareSum, "展示占比合计为 100.00%");
    }

    @Test
    void equivalentExcelSampleMatchesCsvCellByCellAndReproducesT1Answers() throws Exception {
        var parsed = parseStandardSample();
        List<List<String>> sheet = readXlsx("xl/worksheets/sheet1.xml");
        assertEquals(parsed.headers(), sheet.getFirst(), "Excel 表头应与 CSV 完全一致");
        assertEquals(parsed.count() + 1, sheet.size(), "Excel 应为 1 行表头 + 4,216 行数据");

        for (int i = 1; i < sheet.size(); i++) {
            List<String> row = sheet.get(i);
            SalesOrder csv = parsed.orders().get(i - 1);
            assertEquals(7, row.size(), "第 " + (i + 1) + " 行应为 7 列");
            assertEquals(csv.recordNumber(), i + 1, "逻辑记录号应与 CSV 行序一致");
            assertEquals(csv.orderId(), row.get(0));
            assertEquals(csv.orderDate().toString(), row.get(1));
            assertEquals(csv.region(), row.get(2));
            assertEquals(csv.category(), row.get(3));
            assertEquals(csv.channel(), row.get(4));
            assertEquals(csv.amount(), new BigDecimal(row.get(5)).setScale(2), "amount 第 " + (i + 1) + " 行");
            assertEquals(csv.status().name().toLowerCase(Locale.ROOT), row.get(6));
        }

        // 直接以 Excel 单元格为数据源重算 T1（2026-11-09 至 2026-11-15），防止只比格式不算数。
        LocalDate weekStart = LocalDate.of(2026, 11, 9);
        LocalDate weekEnd = LocalDate.of(2026, 11, 15);
        BigDecimal weekSales = new BigDecimal("0.00");
        BigDecimal previousWeekSales = new BigDecimal("0.00");
        int weekOrders = 0;
        Set<LocalDate> coveredDays = new HashSet<>();
        for (int i = 1; i < sheet.size(); i++) {
            List<String> row = sheet.get(i);
            if (!row.get(6).equals("paid") && !row.get(6).equals("shipped")) continue;
            LocalDate date = LocalDate.parse(row.get(1));
            BigDecimal amount = new BigDecimal(row.get(5));
            if (!date.isBefore(weekStart) && !date.isAfter(weekEnd)) {
                weekSales = weekSales.add(amount);
                weekOrders++;
                coveredDays.add(date);
            } else if (!date.isBefore(weekStart.minusWeeks(1)) && !date.isAfter(weekEnd.minusWeeks(1))) {
                previousWeekSales = previousWeekSales.add(amount);
            }
        }
        assertEquals(7, coveredDays.size(), "T1 窗口应覆盖完整 7 天");
        assertEquals(new BigDecimal("394866.00"), weekSales);
        assertEquals(263, weekOrders);
        assertEquals(new BigDecimal("299177.00"), previousWeekSales);
        assertEquals(new BigDecimal("31.98"), growth(weekSales, previousWeekSales));
    }

    // ---------------------------------------------------------------- 边界样本

    @Test
    void duplicateOrderIdRejectsWholeBatchAndLocatesBothRecords() {
        var error = assertThrows(ResponseStatusException.class, () -> parseResource("sample-duplicate-order.csv"));
        assertEquals(422, error.getStatusCode().value());
        assertTrue(error.getReason().contains("第 5 条记录"), error.getReason());
        assertTrue(error.getReason().contains("与第 3 条记录重复"), error.getReason());

        // 同一文件把重复单改为新单号后应整体通过，证明失败只由重复单号引起
        String fixed = readResource("sample-duplicate-order.csv").replace("D1002,2026-11-04", "D1004,2026-11-04");
        var parsed = parser.parse(fixed.getBytes(StandardCharsets.UTF_8), Map.of());
        assertEquals(5, parsed.count());
    }

    @Test
    void badAmountSampleRejectsWholeFileAtFirstBadRowAndEachBadValueIsLocated() {
        String sample = readResource("sample-bad-amount.csv");
        var error = assertThrows(ResponseStatusException.class,
                () -> parser.parse(sample.getBytes(StandardCharsets.UTF_8), Map.of()));
        assertEquals(422, error.getStatusCode().value());
        assertTrue(error.getReason().contains("第 3 条记录"), error.getReason());
        assertTrue(error.getReason().contains("非负金额"), error.getReason());

        // 四类错误金额全部改成合法值后，同一份 6 行样本可整体通过，证明拒绝只由错误金额引起。
        String fixed = sample
                .replace("B1002,2026-11-02,-1.00,", "B1002,2026-11-02,100.00,")
                .replace("B1003,2026-11-03,0.012,", "B1003,2026-11-03,12.00,")
                .replace("B1004,2026-11-04,,已付", "B1004,2026-11-04,50.00,已付")
                .replace("B1005,2026-11-05,abc,", "B1005,2026-11-05,200.00,");
        var parsed = parser.parse(fixed.getBytes(StandardCharsets.UTF_8), Map.of());
        assertEquals(6, parsed.count());
        assertEquals(6, parsed.orders().size());

        // 以样本为模板，每次只把第 3 条记录改成一种错误金额，均应整批拒绝并定位到第 3 条记录。
        String template = "订单号,下单日期,订单金额,订单状态,品类,渠道\n"
                + "B1001,2026-11-01,100.00,已付,手机数码,APP\n"
                + "B1002,2026-11-02,%s,已付,手机数码,APP\n"
                + "B1003,2026-11-03,12.00,已付,家用电器,小程序\n";
        for (String bad : List.of("-1.00", "0.012", "", "abc")) {
            var failure = assertThrows(ResponseStatusException.class, () -> parser.parse(
                    template.formatted(bad).getBytes(StandardCharsets.UTF_8), Map.of()), "金额 [" + bad + "]");
            assertEquals(422, failure.getStatusCode().value());
            assertTrue(failure.getReason().contains("第 3 条记录"), failure.getReason());
        }
    }

    @Test
    void refundColumnCannotBeUsedAsOrderAmount() {
        String input = "订单号,下单日期,退款金额,订单状态\n01,2026-11-01,10,paid\n";
        var preview = parser.parse(input.getBytes(StandardCharsets.UTF_8), Map.of());
        assertTrue(preview.issues().stream().anyMatch(issue -> issue.contains("amount")), preview.issues().toString());
        assertTrue(preview.orders().isEmpty(), "列含义未确认时不得产出订单");

        var error = assertThrows(ResponseStatusException.class, () -> parser.parse(
                input.getBytes(StandardCharsets.UTF_8), Map.of("amount", "退款金额")));
        assertEquals(422, error.getStatusCode().value());
        assertTrue(error.getReason().contains("以元为单位"), error.getReason());
    }

    static Stream<Arguments> badAmounts() {
        return Stream.of(
                Arguments.of("-1", "非负金额"),
                Arguments.of("", "非负金额"),
                Arguments.of("0.012", "小数最多两位"),
                Arguments.of("1e8", "非负金额"),
                Arguments.of("abc", "非负金额"),
                Arguments.of("１２３", "非负金额"));
    }

    @ParameterizedTest(name = "金额单元格 [{0}] 被拒绝并定位到第 3 条记录")
    @MethodSource("badAmounts")
    void invalidAmountRejectsWholeFileAndLocatesRow(String amountCell, String messagePart) {
        String input = "订单号,下单日期,订单金额,订单状态\n"
                + "1,2026-11-01,100.00,已付\n"
                + "2,2026-11-02," + amountCell + ",已付\n"
                + "3,2026-11-03,200.00,已付\n";
        var error = assertThrows(ResponseStatusException.class,
                () -> parser.parse(input.getBytes(StandardCharsets.UTF_8), Map.of()));
        assertEquals(422, error.getStatusCode().value());
        assertTrue(error.getReason().contains("第 3 条记录"), error.getReason());
        assertTrue(error.getReason().contains(messagePart), error.getReason());
    }

    @Test
    void amountWithRawCommaBreaksColumnCountAndIsLocated() {
        String input = "订单号,下单日期,订单金额,订单状态\n1,2026-11-01,\"12,345\",已付\n";
        var error = assertThrows(ResponseStatusException.class,
                () -> parser.parse(input.getBytes(StandardCharsets.UTF_8), Map.of()));
        assertEquals(422, error.getStatusCode().value());
        assertTrue(error.getReason().contains("第 2 条记录") || error.getReason().contains("逻辑记录"),
                error.getReason());
    }

    @Test
    void zeroBaseShowsDashInsteadOfGrowth() {
        var orders = parseResource("sample-zero-base.csv").orders();
        when(store.read(dataset("channel", "category"))).thenReturn(orders);

        var result = service.preview(dataset("channel", "category"), YearMonth.of(2027, 1), Map.of(), true);
        var cells = result.cells();

        assertCell(cells, "sales", new BigDecimal("120.00"));
        assertCell(cells, "orders", BigDecimal.ONE);
        assertCell(cells, "avgOrder", new BigDecimal("120.00"));
        assertCell(cells, "refundOrders", BigDecimal.ZERO);
        assertCell(cells, "refundRate", new BigDecimal("0.00"));
        // 上月只有一张已取消单：基期金额为 0.00，但环比不可计算（分母为零），不能写成增长结论
        assertCell(cells, "previous.sales", new BigDecimal("0.00"));
        assertNull(cells.get("mom").value());
        assertEquals("分母为零", cells.get("mom").source().rule());
        // 没有去年同月记录：显示“—”，原因写“对比期无记录”
        assertNull(cells.get("lastYear.sales").value());
        assertEquals("对比期无记录", cells.get("lastYear.sales").source().rule());
        assertNull(cells.get("yoy").value());
        assertEquals("对比期无记录", cells.get("yoy").source().rule());
    }

    @Test
    void missingLastYearKeepsMomAvailable() {
        var orders = parseResource("sample-missing-last-year.csv").orders();
        when(store.read(dataset("channel", "category"))).thenReturn(orders);

        // 只有 2026-10 与 2026-11，没有 2025-11。确认覆盖后环比照常计算。
        var cells = service.preview(dataset("channel", "category"), NOV, Map.of(), true).cells();
        assertCell(cells, "sales", new BigDecimal("120.00"));
        assertCell(cells, "orders", new BigDecimal("2"));
        assertCell(cells, "previous.sales", new BigDecimal("80.00"));
        assertCell(cells, "mom", new BigDecimal("50.00"));
        assertNull(cells.get("lastYear.sales").value());
        assertEquals("对比期无记录", cells.get("lastYear.sales").source().rule());
        assertNull(cells.get("yoy").value());
        assertEquals("对比期无记录", cells.get("yoy").source().rule());

        // APP 渠道同样保留环比：本月 100.00，上月 80.00 → +25.00%
        var appCells = service.preview(dataset("channel", "category"), NOV,
                Map.of(Dimension.CHANNEL, "APP"), true).cells();
        assertCell(appCells, "sales", new BigDecimal("100.00"));
        assertCell(appCells, "previous.sales", new BigDecimal("80.00"));
        assertCell(appCells, "mom", new BigDecimal("25.00"));
        assertNull(appCells.get("yoy").value());

        // 未确认覆盖时，缺日的对比期不能参与环比
        var unconfirmed = service.preview(dataset("channel", "category"), NOV, Map.of(), false).cells();
        assertNull(unconfirmed.get("mom").value());
        assertEquals("本期覆盖未确认", unconfirmed.get("mom").source().rule());
    }

    @Test
    void refundAndCancelledOnlyMonthShowsZeroSalesAndFullRefundRate() {
        var orders = parseResource("sample-refund-only.csv").orders();
        when(store.read(dataset("channel", "category"))).thenReturn(orders);

        var cells = service.preview(dataset("channel", "category"), NOV, Map.of(), true).cells();
        assertCell(cells, "sales", new BigDecimal("0.00"));
        assertCell(cells, "orders", BigDecimal.ZERO);
        assertCell(cells, "refundOrders", new BigDecimal("2"));
        assertCell(cells, "refundBase", new BigDecimal("2"));
        assertCell(cells, "refundRate", new BigDecimal("100.00"));
        assertNull(cells.get("avgOrder").value(), "零成交时平均每单金额应为空");
        assertEquals("分母为零", cells.get("avgOrder").source().rule());
        assertCell(cells, "category.手机数码.sales", new BigDecimal("0.00"));
        assertNull(cells.get("category.手机数码.share").value());
        assertEquals("分母为零", cells.get("category.手机数码.share").source().rule());
    }

    // ---------------------------------------------------------------- 独立预期（不复用被测聚合逻辑）

    /** 独立汇总：直接遍历解析结果，按自然月和渠道筛选后手工累计。 */
    private static Summary sum(List<SalesOrder> orders, YearMonth month, String channel) {
        return sumBetween(orders, month.atDay(1), month.atEndOfMonth(), channel);
    }

    private static Summary sumBetween(List<SalesOrder> orders, LocalDate from, LocalDate to, String channel) {
        BigDecimal sales = new BigDecimal("0.00");
        int paid = 0;
        int refunded = 0;
        for (SalesOrder order : orders) {
            if (order.orderDate().isBefore(from) || order.orderDate().isAfter(to)) continue;
            if (channel != null && !channel.equals(order.channel())) continue;
            if (order.isSale()) {
                sales = sales.add(order.amount());
                paid++;
            } else if (order.status() == SalesOrder.Status.REFUNDED) {
                refunded++;
            }
        }
        return new Summary(sales, paid, refunded);
    }

    private record Summary(BigDecimal sales, int orders, int refunded) {
        BigDecimal avgOrder() {
            return orders == 0 ? null : sales.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP);
        }

        BigDecimal refundRate() {
            int base = orders + refunded;
            return base == 0 ? null : BigDecimal.valueOf(refunded).multiply(HUNDRED)
                    .divide(BigDecimal.valueOf(base), 2, RoundingMode.HALF_UP);
        }
    }

    private static BigDecimal growth(BigDecimal current, BigDecimal base) {
        if (base.signum() == 0) return null;
        return current.subtract(base).multiply(HUNDRED).divide(base, 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal share(BigDecimal part, BigDecimal total) {
        if (total.signum() == 0) return null;
        return part.multiply(HUNDRED).divide(total, 2, RoundingMode.HALF_UP);
    }

    /** README「独立核对样本」表中可手算的三行答案，先核对样本本身，再核对服务结果。 */
    private void againstReadmeTable() throws Exception {
        var orders = parseStandardSample().orders();
        Summary nov = sum(orders, NOV, null);
        Summary oct = sum(orders, OCT, null);
        Summary lastNov = sum(orders, LAST_NOV, null);
        assertEquals(897, lastNov.orders());
        assertEquals(new BigDecimal("1217331.00"), lastNov.sales());
        assertEquals(new BigDecimal("631655.00"), sum(orders, LAST_NOV, "APP").sales());
        assertEquals(951, oct.orders());
        assertEquals(new BigDecimal("1182046.00"), oct.sales());
        assertEquals(new BigDecimal("648412.00"), sum(orders, OCT, "APP").sales());
        assertEquals(1005, nov.orders());
        assertEquals(new BigDecimal("1486980.00"), nov.sales());
        assertEquals(new BigDecimal("822827.00"), sum(orders, NOV, "APP").sales());
    }

    // ---------------------------------------------------------------- Excel 读取（仅用 JDK，不引入额外依赖）

    /** 读取 xlsx 工作表为二维文本表：兼容共享字符串、内联字符串与数值单元格。 */
    private static List<List<String>> readXlsx(String sheetEntry) throws Exception {
        try (ZipFile zip = new ZipFile(EXCEL_SAMPLE.toFile())) {
            List<String> shared = new ArrayList<>();
            ZipEntry sharedEntry = zip.getEntry("xl/sharedStrings.xml");
            if (sharedEntry != null) {
                Document sharedDoc = parseXml(zip, sharedEntry);
                NodeList items = sharedDoc.getElementsByTagNameNS("*", "si");
                for (int i = 0; i < items.getLength(); i++) shared.add(textOf((Element) items.item(i)));
            }
            ZipEntry sheet = zip.getEntry(sheetEntry);
            assertTrue(sheet != null, "工作簿缺少 " + sheetEntry);
            Document document = parseXml(zip, sheet);
            NodeList rowNodes = document.getElementsByTagNameNS("*", "row");
            List<List<String>> rows = new ArrayList<>();
            for (int r = 0; r < rowNodes.getLength(); r++) {
                Element row = (Element) rowNodes.item(r);
                List<String> values = new ArrayList<>();
                NodeList cells = row.getElementsByTagNameNS("*", "c");
                for (int c = 0; c < cells.getLength(); c++) {
                    Element cell = (Element) cells.item(c);
                    int index = columnIndex(cell.getAttribute("r"));
                    while (values.size() <= index) values.add("");
                    values.set(index, cellValue(cell, shared));
                }
                rows.add(values);
            }
            return rows;
        }
    }

    private static Document parseXml(ZipFile zip, ZipEntry entry) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        try (var input = zip.getInputStream(entry)) {
            return factory.newDocumentBuilder().parse(input);
        }
    }

    private static String cellValue(Element cell, List<String> shared) {
        String type = cell.getAttribute("t");
        return switch (type) {
            case "inlineStr" -> textOf(cell);
            case "s" -> {
                NodeList value = cell.getElementsByTagNameNS("*", "v");
                yield value.getLength() == 0 ? "" : shared.get(Integer.parseInt(value.item(0).getTextContent()));
            }
            default -> {
                NodeList value = cell.getElementsByTagNameNS("*", "v");
                yield value.getLength() == 0 ? "" : value.item(0).getTextContent();
            }
        };
    }

    private static String textOf(Element element) {
        StringBuilder text = new StringBuilder();
        NodeList nodes = element.getElementsByTagNameNS("*", "t");
        for (int i = 0; i < nodes.getLength(); i++) text.append(nodes.item(i).getTextContent());
        return text.toString();
    }

    private static int columnIndex(String reference) {
        int index = 0;
        for (char ch : reference.toCharArray()) {
            if (ch < 'A' || ch > 'Z') break;
            index = index * 26 + (ch - 'A' + 1);
        }
        return index - 1;
    }

    // ---------------------------------------------------------------- 辅助

    private CsvOrderParser.Parsed parseStandardSample() throws IOException {
        return parser.parse(Files.readAllBytes(STANDARD_SAMPLE), Map.of());
    }

    private CsvOrderParser.Parsed parseResource(String name) {
        return parser.parse(readResource(name).getBytes(StandardCharsets.UTF_8), Map.of());
    }

    private String readResource(String name) {
        try {
            return Files.readString(EDGE_SAMPLES.resolve(name), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static DatasetSnapshot dataset(String... dimensionCodes) {
        Map<String, String> mapping = new LinkedHashMap<>();
        Map<String, String> labels = Map.of("region", "区域", "category", "品类", "channel", "渠道");
        for (String code : dimensionCodes) mapping.put(code, labels.get(code));
        return new DatasetSnapshot(41L, 7L, Path.of("unused"), CsvOrderParser.columns(mapping));
    }

    private static Map<String, Long> countBy(List<SalesOrder> orders, java.util.function.Function<SalesOrder, String> key) {
        return orders.stream().collect(Collectors.groupingBy(key, TreeMap::new, Collectors.counting()));
    }

    private static void assertCell(Map<String, ReportCell> cells, String key, BigDecimal expected) {
        ReportCell cell = cells.get(key);
        assertTrue(cell != null, "缺少指标 " + key);
        assertEquals(expected, cell.value(), key);
    }
}

