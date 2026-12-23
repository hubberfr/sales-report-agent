package org.example.salesreportagent.session;

/** 任务列表与聊天记录。消息按会话内写入顺序返回。 */
public record ReportSession(long id, String title) {

    public record Message(Role role, String content, String toolCallJson) {}
    public enum Role { USER, ASSISTANT, TOOL }
}
