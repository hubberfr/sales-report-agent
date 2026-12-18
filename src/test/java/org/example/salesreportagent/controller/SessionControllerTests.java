package org.example.salesreportagent.controller;

import org.example.salesreportagent.common.GlobalExceptionHandler;
import org.example.salesreportagent.domain.ReportSession;
import org.example.salesreportagent.service.SessionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 验证会话路由和错误响应，不连接数据库。 */
class SessionControllerTests {

    private final SessionService sessions = mock(SessionService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new SessionController(sessions))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @BeforeEach
    void setUp() {
        when(sessions.create("月报")).thenReturn(42L);
        when(sessions.list()).thenReturn(List.of(new ReportSession(1L, "月报")));
        when(sessions.history(1L)).thenReturn(List.of(
                new ReportSession.Message(ReportSession.Role.USER, "查看月报", null)));
        when(sessions.history(99L)).thenThrow(
                new ResponseStatusException(HttpStatus.NOT_FOUND, "任务不存在"));
    }

    @Test
    void createAndListSessions() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"月报\"}"))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(body(created).contains("42"));

        MvcResult listed = mockMvc.perform(get("/api/sessions"))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(body(listed).contains("月报"));
    }

    @Test
    void historyIsScopedToTheSession() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/sessions/1/messages"))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(body(result).contains("查看月报"));
    }

    @Test
    void missingSessionReturns404WithReason() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/sessions/99/messages"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertTrue(body(result).contains("任务不存在"));
    }

    @Test
    void chatSendIsExplicitlyNotImplemented() throws Exception {
        mockMvc.perform(post("/api/sessions/1/messages")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"text\":\"出一份月报\"}"))
                .andExpect(status().isNotImplemented());
    }

    @Test
    void malformedJsonReturns400() throws Exception {
        mockMvc.perform(post("/api/sessions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{"))
                .andExpect(status().isBadRequest());
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
