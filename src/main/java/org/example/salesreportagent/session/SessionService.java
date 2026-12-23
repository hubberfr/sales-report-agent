package org.example.salesreportagent.session;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.example.salesreportagent.session.persistence.ChatMessageEntity;
import org.example.salesreportagent.session.persistence.ChatMessageMapper;
import org.example.salesreportagent.session.persistence.SessionEntity;
import org.example.salesreportagent.session.persistence.SessionMapper;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;

/** 会话与消息的业务逻辑，数据读写通过 MyBatis-Plus Mapper。 */
@Service
public class SessionService {

    private static final int TITLE_LIMIT = 160;
    private static final String DEFAULT_TITLE = "新任务";

    private final SessionMapper sessionMapper;
    private final ChatMessageMapper messageMapper;

    public SessionService(SessionMapper sessionMapper, ChatMessageMapper messageMapper) {
        this.sessionMapper = sessionMapper;
        this.messageMapper = messageMapper;
    }

    public long create(String title) {
        String normalized = title == null ? "" : title.strip();
        if (normalized.isEmpty()) {
            normalized = DEFAULT_TITLE;
        }
        if (normalized.length() > TITLE_LIMIT) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "任务标题不能超过 160 个字符");
        }
        SessionEntity session = new SessionEntity();
        session.setTitle(normalized);
        sessionMapper.insert(session);
        if (session.getId() == null) {
            throw new IllegalStateException("未能取得新建任务的编号");
        }
        return session.getId();
    }

    public List<ReportSession> list() {
        return sessionMapper.selectList(new LambdaQueryWrapper<SessionEntity>()
                        .orderByDesc(SessionEntity::getUpdatedAt)
                        .orderByDesc(SessionEntity::getId))
                .stream()
                .map(entity -> new ReportSession(entity.getId(), entity.getTitle()))
                .toList();
    }

    public List<ReportSession.Message> history(long sessionId) {
        requireSession(sessionId);
        return messageMapper.selectList(new LambdaQueryWrapper<ChatMessageEntity>()
                        .eq(ChatMessageEntity::getSessionId, sessionId)
                        .orderByAsc(ChatMessageEntity::getId))
                .stream()
                .map(entity -> new ReportSession.Message(
                        ReportSession.Role.valueOf(entity.getRole()),
                        entity.getContent(),
                        entity.getToolCallJson()))
                .toList();
    }

    @Transactional
    public void append(long sessionId, ReportSession.Message message) {
        requireSession(sessionId);
        ChatMessageEntity entity = new ChatMessageEntity();
        entity.setSessionId(sessionId);
        entity.setRole(message.role().name());
        entity.setContent(message.content());
        entity.setToolCallJson(message.toolCallJson());
        messageMapper.insert(entity);
        touch(sessionId);
    }

    public void touch(long sessionId) {
        SessionEntity update = new SessionEntity();
        update.setId(sessionId);
        update.setUpdatedAt(LocalDateTime.now());
        sessionMapper.updateById(update);
    }

    public void requireSession(long sessionId) {
        if (sessionMapper.selectById(sessionId) == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "任务不存在");
        }
    }
}
