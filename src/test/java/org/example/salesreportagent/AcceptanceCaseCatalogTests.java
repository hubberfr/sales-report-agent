package org.example.salesreportagent;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 任务 M1-04 用例表自身的守卫测试。
 *
 * <p>校验 32 条验收用例的条数、分组、公开/留验比例与字段完整性，并确认九项 P0 和
 * 六个验收场景（T1–T6）在公开用例中均有覆盖；同时检查边界样本文件存在且被用例引用。
 * 这里只校验测试资产与预期结构，不依赖尚未实现的业务功能。
 */
class AcceptanceCaseCatalogTests {

    private static final Path ACCEPTANCE = Path.of("src/test/resources/acceptance");
    private static final Path CATALOG = ACCEPTANCE.resolve("test-cases.csv");
    private static final Path PUBLIC_TABLE = Path.of("docs/验收用例表-订单样本.md");
    private static final List<String> HEADER = List.of("case_id", "group", "visibility", "p0", "scenario",
            "input", "operation", "expected", "basis", "stage");
    private static final List<String> GROUPS = List.of("数据接入", "指标与时间", "模板与数字校验", "对话与会话隔离", "异常与运行");
    private static final Set<String> P0_CODES = Set.of("A1", "A2", "B1", "B2", "C1", "C2", "C3", "D1", "D2");
    private static final Set<String> SCENARIO_CODES = Set.of("T1", "T2", "T3", "T4", "T5", "T6");

    private record Case(String id, String group, String visibility, String p0, String scenario,
                        String input, String operation, String expected, String basis, String stage) {
        Set<String> p0Set() {
            return tokens(p0);
        }

        Set<String> scenarioSet() {
            return tokens(scenario);
        }

        boolean publicCase() {
            return "公开".equals(visibility);
        }

        boolean executedNow() {
            return stage.contains("本次已执行");
        }
    }

    @Test
    void catalogKeeps32CasesAs24PublicAnd8HiddenAcrossFiveGroups() throws Exception {
        List<Case> cases = loadCases();
        assertEquals(32, cases.size(), "应沿用 32 条用例");
        assertEquals(32, cases.stream().map(Case::id).distinct().count(), "用例编号必须唯一");
        for (int i = 0; i < cases.size(); i++) {
            assertEquals("TC-%02d".formatted(i + 1), cases.get(i).id(), "编号连续且从 TC-01 开始");
        }

        Map<String, Long> byGroup = cases.stream().collect(Collectors.groupingBy(Case::group, Collectors.counting()));
        assertEquals(Map.of("数据接入", 6L, "指标与时间", 8L, "模板与数字校验", 6L, "对话与会话隔离", 6L, "异常与运行", 6L),
                byGroup, "五组条数应为 6/8/6/6/6");

        Map<String, Long> byVisibility = cases.stream().collect(Collectors.groupingBy(Case::visibility, Collectors.counting()));
        assertEquals(Map.of("公开", 24L, "留验", 8L), byVisibility, "24 条开发期可见 + 8 条留验");

        for (String group : GROUPS) {
            assertTrue(cases.stream().anyMatch(c -> c.group().equals(group) && c.publicCase()), group + " 应有公开用例");
            assertTrue(cases.stream().anyMatch(c -> c.group().equals(group) && !c.publicCase()), group + " 应有留验用例");
        }

        for (Case c : cases) {
            assertFalse(c.input().isBlank(), c.id() + " 缺少输入");
            assertFalse(c.operation().isBlank(), c.id() + " 缺少操作");
            assertFalse(c.expected().isBlank(), c.id() + " 缺少预期");
            assertTrue(c.expected().length() >= 12, c.id() + " 预期结果过于笼统，无法独立判定");
            assertFalse(c.basis().isBlank(), c.id() + " 缺少预期依据");
            assertFalse(c.stage().isBlank(), c.id() + " 缺少执行状态");
        }
    }

    @Test
    void catalogCoversAllNineP0AndSixAcceptanceScenariosInPublicCases() throws Exception {
        List<Case> cases = loadCases();
        for (Case c : cases) {
            assertFalse(c.p0Set().isEmpty() && c.scenarioSet().isEmpty(),
                    c.id() + " 至少应关联一项 P0 或一个验收场景");
            assertTrue(P0_CODES.containsAll(c.p0Set()), c.id() + " 含未知 P0 编号：" + c.p0Set());
            assertTrue(SCENARIO_CODES.containsAll(c.scenarioSet()), c.id() + " 含未知验收场景：" + c.scenarioSet());
        }

        Set<String> allP0 = cases.stream().flatMap(c -> c.p0Set().stream()).collect(Collectors.toCollection(TreeSet::new));
        Set<String> allScenarios = cases.stream().flatMap(c -> c.scenarioSet().stream()).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(new TreeSet<>(P0_CODES), allP0, "九项 P0 应全部有用例");
        assertEquals(new TreeSet<>(SCENARIO_CODES), allScenarios, "T1–T6 应全部有用例");

        List<Case> publicCases = cases.stream().filter(Case::publicCase).toList();
        Set<String> publicP0 = publicCases.stream().flatMap(c -> c.p0Set().stream()).collect(Collectors.toCollection(TreeSet::new));
        Set<String> publicScenarios = publicCases.stream().flatMap(c -> c.scenarioSet().stream()).collect(Collectors.toCollection(TreeSet::new));
        assertEquals(new TreeSet<>(P0_CODES), publicP0, "仅靠 24 条公开用例也应覆盖九项 P0");
        assertEquals(new TreeSet<>(SCENARIO_CODES), publicScenarios, "仅靠 24 条公开用例也应覆盖 T1–T6");

        assertEquals(Set.of("T1"), byId(cases, "TC-10").scenarioSet());
        assertEquals(Set.of("T2"), byId(cases, "TC-18").scenarioSet());
        assertEquals(Set.of("T3"), byId(cases, "TC-19").scenarioSet());
        assertEquals(Set.of("T4"), byId(cases, "TC-08").scenarioSet());
        assertEquals(Set.of("T5"), byId(cases, "TC-27").scenarioSet());
        assertEquals(Set.of("T6"), byId(cases, "TC-17").scenarioSet());
    }

    @Test
    void everyCaseIsExecutedNowOrAssignedToALaterTask() throws Exception {
        List<Case> cases = loadCases();
        long executedNow = cases.stream().filter(Case::executedNow).count();
        long publicExecutedNow = cases.stream().filter(Case::publicCase).filter(Case::executedNow).count();
        assertEquals(17, executedNow, "当前已有 17 条用例的样本/数值/规则预期可由工程测试直接判定");
        assertEquals(14, publicExecutedNow, "其中公开可执行 14 条，留验可执行 3 条");
        cases.stream().filter(c -> !c.executedNow()).forEach(c -> assertTrue(c.stage().contains("待任务"),
                c.id() + " 尚未执行时必须在状态列写清所依赖的任务：" + c.stage()));
    }

    @Test
    void boundarySamplesExistAndAreReferencedByCatalog() throws Exception {
        List<Case> cases = loadCases();
        String inputs = cases.stream().map(Case::input).collect(Collectors.joining("\n"));
        for (String sample : List.of("orders.xlsx", "sample-duplicate-order.csv", "sample-bad-amount.csv",
                "sample-zero-base.csv", "sample-missing-last-year.csv", "sample-refund-only.csv")) {
            assertTrue(Files.isRegularFile(ACCEPTANCE.resolve(sample)), "缺少样本文件：" + sample);
            assertTrue(inputs.contains(sample), "用例表输入列未引用样本：" + sample);
        }
        assertTrue(Files.size(ACCEPTANCE.resolve("orders.xlsx")) > 0, "等值 Excel 不能为空文件");
    }

    @Test
    void publicTableListsVisibleCasesWithoutLeakingHiddenAnswers() throws Exception {
        List<Case> cases = loadCases();
        String doc = Files.readString(PUBLIC_TABLE, StandardCharsets.UTF_8);
        int hiddenSection = doc.indexOf("## 留验用例");
        assertTrue(hiddenSection > 0, "公开用例表应说明留验用例由测试保管");
        String publicPart = doc.substring(0, hiddenSection);
        for (Case c : cases) {
            if (c.publicCase()) assertTrue(publicPart.contains("| " + c.id() + " |"), "公开用例表缺少 " + c.id());
            else assertFalse(publicPart.contains("| " + c.id() + " |"), "留验用例 " + c.id() + " 不应出现在公开明细中");
        }
        assertFalse(doc.contains("9,999,999.99"), "留验变体答案不应写入公开文档");
        assertFalse(doc.contains("19.995%"), "留验阈值边界答案不应写入公开文档");
    }

    private static Case byId(List<Case> cases, String id) {
        return cases.stream().filter(c -> c.id().equals(id)).findFirst().orElseThrow();
    }

    private static Set<String> tokens(String value) {
        return List.of(value.split("、")).stream()
                .map(String::strip)
                .filter(token -> !token.isEmpty() && !token.equals("—"))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<Case> loadCases() throws Exception {
        List<Case> cases = new ArrayList<>();
        try (CSVParser parser = CSVParser.parse(new StringReader(Files.readString(CATALOG, StandardCharsets.UTF_8)),
                CSVFormat.DEFAULT)) {
            List<CSVRecord> records = parser.getRecords();
            assertEquals(HEADER, records.getFirst().toList(), "用例表表头不符合约定");
            for (int i = 1; i < records.size(); i++) {
                CSVRecord r = records.get(i);
                assertEquals(HEADER.size(), r.size(), "第 " + (i + 1) + " 条用例列数不符");
                cases.add(new Case(r.get(0), r.get(1), r.get(2), r.get(3), r.get(4), r.get(5), r.get(6), r.get(7), r.get(8), r.get(9)));
            }
        }
        return cases;
    }
}
