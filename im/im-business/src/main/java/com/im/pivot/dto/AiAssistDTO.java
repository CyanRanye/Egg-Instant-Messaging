package com.im.pivot.dto;

import java.util.List;

/**
 * 对话小助手 / 群聊助手请求体。
 *
 * <p>前端只传结构化字段，<b>不传拼好的提示词</b>：一旦让前端拼字符串，
 * 任何人都能改包绕过角色约束、替换系统提示词。拼接统一在后端完成。</p>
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
     * 一条聊天记录。
     *
     * <p>{@code from} 的语义随角色类型变化：</p>
     * <ul>
     *   <li>私聊（roleType=1）：{@code me} 表示本人，其余一律渲染成「对方」——
     *       前端不需要传对方用户名，也就不会把对方身份送到第三方模型；</li>
     *   <li>群聊（roleType=2）：{@code me} 表示本人，其余是发言人的用户名原值。
     *       群里十几号人，用「成员A/B/C」这种标签既认不出是谁，滑动窗口下同一人
     *       还会在两次调用间变成不同标签，摘要归属会直接失真。</li>
     * </ul>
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
