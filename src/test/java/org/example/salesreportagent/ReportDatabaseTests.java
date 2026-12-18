package org.example.salesreportagent;

import java.math.BigDecimal;
import java.sql.DriverManager;
import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(named = "REPORT_DB_TEST", matches = "true")
@Transactional
class ReportDatabaseTests {

    @Autowired JdbcTemplate db;
    @Autowired Environment env;

    // Spring 将同一测试中的写操作放在同一事务中，结束后自动回滚。
    private long insert(String sql, Object... args) {
        db.update(sql, args);
        return db.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
    }

    private long newSession() {
        return insert("INSERT INTO report_session (title) VALUES ('月报测试')");
    }

    private long snapshot(long session) {
        return insert("""
                INSERT INTO dataset (session_id, source_type, source_name, file_path, schema_json, row_count)
                VALUES (?, 'CSV', 'test.csv', 'test/rows.csv', '{}', 1)
                """, session);
    }

    private long version(long session, long dataset, int number, boolean verified) {
        return insert("""
                INSERT INTO report (session_id, dataset_id, version, template_type,
                                    plan_json, result_json, verify_status, file_path)
                VALUES (?, ?, ?, 'MONTHLY', '{"month":"2026-11"}', '{}', ?, ?)
                """, session, dataset, number, verified, "test/report-v" + number + ".html");
    }

    private void rejects(int mysqlCode, Runnable command) {
        var ex = assertThrows(DataAccessException.class, command::run);
        var cause = assertInstanceOf(SQLException.class, ex.getMostSpecificCause());
        assertEquals(mysqlCode, cause.getErrorCode());
    }

    @Test
    void isolatesSnapshotsAndVersionsBySession() {
        long a = newSession(), b = newSession();
        long da = snapshot(a), dbId = snapshot(b);
        version(a, da, 1, true);
        long second = version(a, da, 2, true);
        version(b, dbId, 1, true);
        assertEquals(second, db.queryForObject(
                "SELECT id FROM report WHERE session_id=? ORDER BY version DESC LIMIT 1", Long.class, a));
        rejects(1062, () -> snapshot(a));
        rejects(1062, () -> version(a, da, 2, true));
        rejects(1452, () -> version(b, da, 2, true));
    }

    @Test
    void onlyAcceptsVerifiedPositiveVersions() {
        long session = newSession(), dataset = snapshot(session);
        rejects(3819, () -> version(session, dataset, 1, false));
        rejects(3819, () -> version(session, dataset, 0, true));
    }

    @Test
    void preventsTheApplicationFromOverwritingPublishedData() {
        rejects(1142, () -> db.update("UPDATE report SET version=1 WHERE 1=0"));
        rejects(1142, () -> db.update("UPDATE dataset SET row_count=1 WHERE 1=0"));
        rejects(1142, () -> db.update("UPDATE chat_message SET content='' WHERE 1=0"));
    }

    @Test
    void readsConversationAndToolCallsInOrder() {
        long a = newSession(), b = newSession();
        String sql = """
                INSERT INTO chat_message (session_id, role, content, tool_call_json)
                VALUES (?, ?, ?, ?)
                """;
        db.update(sql, a, "USER", "查看月报", null);
        db.update(sql, b, "USER", "另一个会话", null);
        db.update(sql, a, "TOOL", "查询字段", "{\"name\":\"inspectSchema\"}");
        db.update(sql, a, "ASSISTANT", "请选择月份", null);
        var messages = db.queryForList(
                "SELECT content FROM chat_message WHERE session_id=? ORDER BY id", String.class, a);
        assertIterableEquals(java.util.List.of("查看月报", "查询字段", "请选择月份"), messages);
        assertEquals("inspectSchema", db.queryForObject("""
                SELECT tool_call_json->>'$.name' FROM chat_message WHERE session_id=? AND role='TOOL'
                """, String.class, a));
    }

    @Test
    void readerSeesOnlyTheViewAndReproducesNovemberTotals() throws SQLException {
        rejects(1142, () -> db.queryForObject("SELECT COUNT(*) FROM demo_order", Long.class));
        try (var connection = DriverManager.getConnection(env.getRequiredProperty("report.source.url"),
                env.getRequiredProperty("report.source.username"), env.getRequiredProperty("report.source.password"));
             var statement = connection.createStatement()) {
            try (var rows = statement.executeQuery("SELECT COUNT(*) FROM v_sales_order")) {
                assertTrue(rows.next());
                assertEquals(4216, rows.getInt(1));
            }
            try (var rows = statement.executeQuery("""
                    SELECT COUNT(*), SUM(amount), SUM(CASE WHEN channel='APP' THEN amount ELSE 0 END)
                      FROM v_sales_order
                     WHERE order_date >= '2026-11-01' AND order_date < '2026-12-01'
                       AND status IN ('paid','shipped')
                    """)) {
                assertTrue(rows.next());
                assertEquals(1005, rows.getInt(1));
                assertEquals(new BigDecimal("1486980.00"), rows.getBigDecimal(2));
                assertEquals(new BigDecimal("822827.00"), rows.getBigDecimal(3));
            }
            var denied = assertThrows(SQLException.class,
                    () -> statement.executeQuery("SELECT id FROM report_session LIMIT 1"));
            assertEquals(1142, denied.getErrorCode());
            var baseTable = assertThrows(SQLException.class,
                    () -> statement.executeQuery("SELECT order_id FROM demo_order LIMIT 1"));
            assertEquals(1142, baseTable.getErrorCode());
            var write = assertThrows(SQLException.class,
                    () -> statement.executeUpdate("UPDATE v_sales_order SET amount=0 WHERE 1=0"));
            assertEquals(1142, write.getErrorCode());
        }
    }
}
