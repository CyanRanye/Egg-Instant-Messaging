package com.im.pivot.config;

/**
 * 对话模型配置
 *
 * <p>刻意<b>不包含</b> systemPrompt：通用对话页是不带任何角色设定的裸模型对话。
 * 需要人设的场景请走 {@code ai_role} 表（对话小助手 / 群聊助手），
 * 这样「哪里有人设、人设是什么」有唯一事实来源，不会散落在代码里。</p>
 *
 * @param endpointId 方舟推理接入点 ID（ep-xxxxxxxx）
 * @param label      展示名，前端与管控台下拉框使用
 */
public record ModelConfig(String endpointId, String label) {
}
