package com.im.pivot.dto;

import java.util.List;

/**
 * 对话小助手 / 群聊助手请求体。
 *
 * @param roleCode    角色业务键，如 private_reply_helper / group_digest
 * @param windowSize  取最近多少条消息（私聊 10/20，群聊 50/100/200，服务端会按角色类型收敛）
 * @param question    用户自己的提问；群聊可为空（「一键看重点」不该逼用户先打字）
 * @param messages    前端内存里的聊天记录快照，按时间正序
 * @param groupName   群名，仅群聊角色使用
 * @param memberCount 群成员数，仅群聊角色使用
 */
public record AiAssistDTO(String roleCode,
                          Integer windowSize,
                          String question,
                          List<AssistMessage> messages,
                          String groupName,
                          Integer memberCount) {

    /** 兼容只关心消息内容的调用方（私聊场景） */
    public AiAssistDTO(String roleCode, Integer windowSize, String question,
                       List<AssistMessage> messages) {
        this(roleCode, windowSize, question, messages, null, null);
    }

    /**
     * 一条聊天记录
     *
     * @param from    视角标记：me 或发言人用户名
     * @param content 文本内容；图片/语音由前端降级成 [图片] / [语音]
     * @param time    展示用时间，如 21:03
     */
    public record AssistMessage(String from, String content, String time) {
        public boolean fromMe() {
            return "me".equalsIgnoreCase(from);
        }
    }
}
