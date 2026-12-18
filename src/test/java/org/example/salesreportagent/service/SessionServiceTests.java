package org.example.salesreportagent.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.example.salesreportagent.domain.ReportSession;
import org.example.salesreportagent.entity.ChatMessageEntity;
import org.example.salesreportagent.mapper.ChatMessageMapper;
import org.example.salesreportagent.mapper.SessionMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 用真实 MySQL 验证会话和消息的存取，写入在事务中回滚。 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "REPORT_DB_TEST", matches = "true")
@Transactional
class SessionServiceTests {

    @Autowired
    SessionService service;

    @Autowired
    SessionMapper sessionMapper;

    @Autowired
    ChatMessageMapper messageMapper;

    @Test
    void createsListsAndReadsMessagesInOrder() {
        long id = service.create("  月报  ");
        assertTrue(service.list().stream().anyMatch(s -> s.id() == id && s.title().equals("月报")));
        assertNotNull(sessionMapper.selectById(id));

        service.append(id, new ReportSession.Message(ReportSession.Role.USER, "查看月报", null));
        service.append(id, new ReportSession.Message(ReportSession.Role.TOOL, "查询字段",
                "{\"name\":\"inspectSchema\"}"));
        service.append(id, new ReportSession.Message(ReportSession.Role.ASSISTANT, "请选择月份", null));

        var history = service.history(id);
        assertEquals(3, history.size());
        assertEquals("查看月报", history.get(0).content());
        assertEquals(ReportSession.Role.TOOL, history.get(1).role());
        // MySQL 的 JSON 列会规范化空白，只检查内容不比较字面格式。
        assertTrue(history.get(1).toolCallJson().contains("inspectSchema"));
        assertNull(history.get(2).toolCallJson());
        assertEquals(3L, messageMapper.selectCount(new LambdaQueryWrapper<ChatMessageEntity>()
                .eq(ChatMessageEntity::getSessionId, id)));
    }

    @Test
    void blankTitleFallsBackToDefault() {
        long id = service.create("   ");
        assertTrue(service.list().stream().anyMatch(s -> s.id() == id && s.title().equals("新任务")));
    }
}
