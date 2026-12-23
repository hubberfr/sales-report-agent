package org.example.salesreportagent.dataset;

import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;
import org.example.salesreportagent.domain.DatasetSnapshot.Column;
import org.example.salesreportagent.domain.DatasetSnapshot.Role;
import org.example.salesreportagent.domain.SalesOrder;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

@Component
public class CsvOrderParser {
    private static final int MAX_ROWS = 10_000;
    private static final ZoneId STORE_ZONE = ZoneId.of("Asia/Shanghai");
    private static final Pattern AMOUNT = Pattern.compile("[0-9]{1,16}(?:\\.[0-9]{1,2})?");
    private static final List<String> REQUIRED = List.of("order_id", "order_date", "amount", "status");
    private static final Map<String, List<String>> ALIASES = Map.of(
            "order_id", List.of("订单号", "订单编号", "订单id"),
            "order_date", List.of("下单日期", "订单日期", "下单日", "下单时间"),
            "amount", List.of("金额", "订单金额", "销售金额", "订单金额(元)", "销售金额(元)", "金额(元)"),
            "status", List.of("订单状态", "状态"),
            "region", List.of("区域", "地区", "大区"),
            "category", List.of("品类", "类目", "商品分类"),
            "channel", List.of("渠道", "销售渠道"));
    private static final List<Column> COLUMNS = List.of(
            new Column("order_id", "TEXT", Role.ID), new Column("order_date", "DATE", Role.TIME),
            new Column("amount", "DECIMAL", Role.MEASURE), new Column("status", "ENUM", Role.STATUS),
            new Column("region", "TEXT", Role.DIMENSION), new Column("category", "TEXT", Role.DIMENSION),
            new Column("channel", "TEXT", Role.DIMENSION));

    public record Parsed(List<String> headers, Map<String, String> mapping, List<String> issues,
                         int count, List<SalesOrder> orders, Map<String, Integer> blankDimensions) {}

    public static List<Column> columns(Map<String, String> mapping) {
        return COLUMNS.stream().filter(c -> mapping.containsKey(c.code())).toList();
    }

    public Parsed parse(byte[] bytes, Map<String, String> overrides) {
        // 在解析引号之前跳过 BOM，否则首列被双引号包裹时会误识别。
        int offset = bytes.length >= 3 && bytes[0] == (byte) 0xef && bytes[1] == (byte) 0xbb
                && bytes[2] == (byte) 0xbf ? 3 : 0;
        var input = new ByteArrayInputStream(bytes, offset, bytes.length - offset);
        var reader = new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder());
        int count = 0;
        boolean headerRead = false;
        try (CSVParser csv = CSVFormat.RFC4180.parse(reader)) {
            var iterator = csv.iterator();
            if (!iterator.hasNext()) throw invalid("CSV 文件为空");
            List<String> headers = iterator.next().stream().map(String::strip).toList();
            headerRead = true;
            if (headers.stream().anyMatch(String::isEmpty)
                    || headers.stream().map(CsvOrderParser::normalize).distinct().count() != headers.size()) {
                throw invalid("第 1 条记录的表头为空或重名，请先修正");
            }

            List<String> issues = new ArrayList<>();
            Map<String, String> mapping = resolve(headers, overrides, issues);
            Map<String, Integer> indexes = new HashMap<>();
            mapping.forEach((code, header) -> indexes.put(code, headers.indexOf(header)));
            List<SalesOrder> orders = new ArrayList<>();
            Map<String, Long> seen = new HashMap<>();
            Map<String, Integer> blanks = new LinkedHashMap<>();
            var dimensions = columns(mapping).stream().filter(c -> c.role() == Role.DIMENSION).toList();
            while (iterator.hasNext()) {
                CSVRecord record = iterator.next();
                if (++count > MAX_ROWS) {
                    throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE, "CSV 超过 10,000 行，请拆分");
                }
                if (record.size() != headers.size()) throw rowError(record, "列数与表头不一致");
                for (Column dimension : dimensions) {
                    if (record.get(indexes.get(dimension.code())).isBlank()) {
                        blanks.merge(dimension.code(), 1, Integer::sum);
                    }
                }
                // 未确认列含义时仅检查文件结构。确认后按用户选择重新解析整份原始字节。
                if (!issues.isEmpty()) continue;
                SalesOrder order = readOrder(record, indexes);
                Long previous = seen.putIfAbsent(order.orderId(), order.recordNumber());
                if (previous != null) throw rowError(record, "order_id 与第 " + previous + " 条记录重复");
                orders.add(order);
            }
            if (count == 0) throw invalid("CSV 只有表头，没有订单");
            return new Parsed(headers, mapping, issues, count, orders, blanks);
        } catch (IOException | UncheckedIOException e) {
            if (e instanceof CharacterCodingException || e.getCause() instanceof CharacterCodingException) {
                throw invalid("文件编码错误，请上传 UTF-8 CSV");
            }
            throw invalid("CSV 逻辑记录 " + (headerRead ? count + 2 : 1) + " 附近格式错误，请检查引号");
        }
    }

    private Map<String, String> resolve(List<String> headers, Map<String, String> overrides, List<String> issues) {
        if (!ALIASES.keySet().containsAll(overrides.keySet()) || !headers.containsAll(overrides.values())) {
            throw invalid("映射必须使用支持的标准字段和本次文件的原始列名");
        }
        for (String header : overrides.values()) {
            if (normalize(header).matches(".*(手机|电话|身份证|用户编号|用户id|user_id|phone|mobile).*")) {
                throw invalid("个人标识列不能映射为报表字段");
            }
        }
        Map<String, String> mapping = new LinkedHashMap<>();
        for (Column column : COLUMNS) {
            String code = column.code();
            if (overrides.containsKey(code)) {
                mapping.put(code, overrides.get(code));
                continue;
            }
            var candidates = headers.stream().filter(header -> {
                String key = normalize(header);
                return code.equals(key) || ALIASES.get(code).contains(key);
            }).toList();
            if (candidates.size() == 1) mapping.put(code, candidates.getFirst());
            else if (candidates.size() > 1) issues.add(code + " 存在多个候选列，请选择：" + String.join("、", candidates));
            else if (REQUIRED.contains(code)) issues.add("缺少 " + code + "，请指定对应列或重新上传");
        }
        if (new HashSet<>(mapping.values()).size() != mapping.size()) throw invalid("同一原始列不能重复使用");
        String amount = mapping.get("amount");
        if (amount != null && (amount.contains("退款") || amount.contains("分") || amount.contains("万元")
                || normalize(amount).contains("refund") || normalize(amount).contains("cent"))) {
            throw invalid("amount 必须使用以元为单位的订单金额列");
        }
        return mapping;
    }

    private static String normalize(String header) {
        return header.toLowerCase(Locale.ROOT).replace('（', '(').replace('）', ')');
    }

    private static LocalDate orderDate(String raw) {
        String value = raw.strip().replace(' ', 'T');
        if (!value.contains("T")) return LocalDate.parse(value);
        if (value.endsWith("Z") || value.indexOf('+', 10) >= 0 || value.indexOf('-', 10) >= 0) {
            return OffsetDateTime.parse(value).atZoneSameInstant(STORE_ZONE).toLocalDate();
        }
        return LocalDateTime.parse(value).toLocalDate();
    }

    private SalesOrder readOrder(CSVRecord record, Map<String, Integer> indexes) {
        String id = record.get(indexes.get("order_id")).strip();
        if (id.isEmpty()) throw rowError(record, "order_id 不能为空");
        LocalDate date;
        try {
            date = orderDate(record.get(indexes.get("order_date")));
        } catch (DateTimeParseException e) {
            throw rowError(record, "order_date 必须是有效日期，格式为 yyyy-MM-dd");
        }
        String amount = record.get(indexes.get("amount")).strip();
        if (!AMOUNT.matcher(amount).matches()) {
            throw rowError(record, "amount 必须为非负金额，整数最多 16 位，小数最多两位");
        }
        var status = switch (record.get(indexes.get("status")).strip().toLowerCase(Locale.ROOT)) {
            case "paid", "已付", "已付款", "已支付" -> SalesOrder.Status.PAID;
            case "shipped", "已发货" -> SalesOrder.Status.SHIPPED;
            case "refunded", "全额退款", "已退款" -> SalesOrder.Status.REFUNDED;
            case "cancelled", "已取消" -> SalesOrder.Status.CANCELLED;
            default -> throw rowError(record, "status 只支持已付、已发货、全额退款或已取消");
        };
        return new SalesOrder(record.getRecordNumber(), id, date, new BigDecimal(amount).setScale(2), status,
                dimension(record, indexes.get("region")), dimension(record, indexes.get("category")),
                dimension(record, indexes.get("channel")));
    }

    private String dimension(CSVRecord record, Integer index) {
        if (index == null) return null;
        String value = record.get(index).strip();
        return value.isEmpty() ? "未标注" : value;
    }

    private static ResponseStatusException rowError(CSVRecord record, String problem) {
        return invalid("第 " + record.getRecordNumber() + " 条记录：" + problem);
    }

    private static ResponseStatusException invalid(String problem) {
        return new ResponseStatusException(HttpStatus.valueOf(422), problem);
    }
}
