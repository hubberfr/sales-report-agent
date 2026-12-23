package org.example.salesreportagent.dataset;

import org.example.salesreportagent.domain.SalesOrder;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class CsvOrderParserTests {
    private static final String HEADER = "订单号,下单日期,订单金额,订单状态\n";
    private final CsvOrderParser parser = new CsvOrderParser();

    private CsvOrderParser.Parsed parse(String data) {
        return parser.parse(data.getBytes(StandardCharsets.UTF_8), Map.of());
    }

    @Test
    void readsBomQuotedFieldsEscapesMultilineAndLeadingZeros() {
        var parsed = parse("\uFEFF\"订单号\",下单日期,金额（元）,订单状态,品类,渠道,备注\r\n"
                + "0001,2026-11-01,50.5,已发货,\"书,报\"\"刊\"\"\",,\"跨行\n备注\"\r\n"
                + "0002,2026-11-02,0,已取消,文具,APP,普通");
        assertEquals(2, parsed.count());
        var first = parsed.orders().getFirst();
        assertEquals("0001", first.orderId());
        assertEquals("50.50", first.amount().toPlainString());
        assertEquals(SalesOrder.Status.SHIPPED, first.status());
        assertEquals("书,报\"刊\"", first.category());
        assertEquals("未标注", first.channel());
        assertEquals(Map.of("channel", 1), parsed.blankDimensions());
        assertNull(first.region());
        assertEquals(3, parsed.orders().getLast().recordNumber());
        assertFalse(parsed.mapping().containsValue("备注"));
    }

    @Test
    void ambiguousAndMissingColumnsRequireSelection() {
        String input = "订单号,下单日期,金额,销售金额,单据状态\n01,2026-01-02,7,55,paid";
        var preview = parse(input);
        assertEquals(2, preview.issues().size());
        assertTrue(preview.orders().isEmpty());
        var result = parser.parse(input.getBytes(StandardCharsets.UTF_8),
                Map.of("amount", "销售金额", "status", "单据状态"));
        assertEquals("55.00", result.orders().getFirst().amount().toPlainString());
        assertThrows(ResponseStatusException.class, () -> parser.parse(input.getBytes(StandardCharsets.UTF_8),
                Map.of("amount", "订单号")));
    }

    @Test
    void normalizesOffsetTimestampsAndBlocksPrivateColumnMapping() {
        String input = "订单号,下单时间,金额,状态,手机号\n01,2026-10-31T16:30:00Z,7,paid,private-marker";
        assertEquals("2026-11-01", parse(input).orders().getFirst().orderDate().toString());
        assertThrows(ResponseStatusException.class, () -> parser.parse(input.getBytes(StandardCharsets.UTF_8),
                Map.of("channel", "手机号")));
    }

    @Test
    void rejectsWholeInputAndLocatesLogicalRecords() {
        String valid = HEADER + "1,2026-11-01,0,paid\n";
        for (String bad : new String[]{"1,2026-11-02,44,paid", "2,2026-02-29,1,paid", "2,2026-11-01,1,unknown",
                "2,2026-11-01,-1,paid", "2,2026-11-01,,paid", "2,2026-11-01,0.012,paid",
                "2,2026-11-01,1e8,paid", "2,2026-11-01,paid", "2,2026-11-01,1,\"unclosed"}) {
            var e = assertThrows(ResponseStatusException.class, () -> parse(valid + bad));
            assertEquals(422, e.getStatusCode().value());
            assertTrue(e.getReason().contains("3"), e.getReason());
        }
    }

    @Test
    void rejectsEmptyFilesRepeatedHeadersInvalidEncodingAndOverflow() {
        for (String invalid : new String[]{"", HEADER, "订单号,订单号,状态\n1,2,3", "id,,amount\n1,2,3"}) {
            assertThrows(ResponseStatusException.class, () -> parse(invalid));
        }
        assertThrows(ResponseStatusException.class, () -> parser.parse(new byte[]{(byte) 0xff}, Map.of()));
        StringBuilder input = new StringBuilder(HEADER);
        for (int i = 0; i < 10000; i++) input.append(i).append(",2026-01-01,1,paid\n");
        assertEquals(10000, parse(input.toString()).orders().size());
        var error = assertThrows(ResponseStatusException.class,
                () -> parse(input.append("10000,2026-01-01,1,paid").toString()));
        assertEquals(413, error.getStatusCode().value());
    }
}
