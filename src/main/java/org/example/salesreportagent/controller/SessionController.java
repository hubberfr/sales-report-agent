package org.example.salesreportagent.controller;

import org.example.salesreportagent.domain.ReportSession;
import org.example.salesreportagent.service.ReportService;
import org.example.salesreportagent.service.SessionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** 会话（任务）接口：创建、列表、消息历史已可用；对话发送等任务 14 再接。 */
@RestController
@RequestMapping("/api/sessions")
public class SessionController {

    private final SessionService sessions;

    public SessionController(SessionService sessions) {
        this.sessions = sessions;
    }

    @PostMapping
    public long create(@RequestBody(required = false) CreateSession request) {
        return sessions.create(request == null ? null : request.title());
    }

    @GetMapping
    public List<ReportSession> list() {
        return sessions.list();
    }

    @GetMapping("/{sessionId}/messages")
    public List<ReportSession.Message> history(@PathVariable long sessionId) {
        return sessions.history(sessionId);
    }

    @PostMapping("/{sessionId}/messages")
    public ReportService.Result send(@PathVariable long sessionId, @RequestBody SendMessage request) {
        throw new ResponseStatusException(HttpStatus.NOT_IMPLEMENTED, "对话入口将在任务 14 实现");
    }

    public record CreateSession(String title) {
    }

    public record SendMessage(String requestId, String text, Integer baseVersion, String answerRef) {
    }
}
