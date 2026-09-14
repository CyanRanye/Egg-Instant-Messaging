package com.im.pivot.dto;

import java.util.List;

/**
 * 流式对话请求体
 */
public record ChatStreamDTO(String message, List<HistoryMessage> history) {
    // 历史消息记录
    public record HistoryMessage(String role, String content) {
        // 是否是用户角色
        public boolean isUser() {
            return "user".equals(role);
        }
        // 是否是助手角色
        public boolean isAssistant() {
            return "assistant".equals(role);
        }
    }
}