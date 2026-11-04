package com.im.pivot.service;

import com.im.pivot.dto.AiAssistDTO;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * AI 助手：根据聊天记录产出建议（私聊）或摘要（群聊）。
 *
 * <p>注意这个功能的边界——<b>只产出文本，不写入任何消息表、不调用发消息链路</b>。
 * 是否采用、何时发送，完全由用户自己决定，避免滑向「AI 代聊」。</p>
 *
 * <p>不做应用层限流：按业务要求不设每日次数与并发闸门，任何登录用户随时可调。
 * 网关侧 {@code ai_route} 的 Sentinel 规则（20 次/秒）仍在生效，那是全局兜底。</p>
 */
public interface AiAssistService {
    /**
     * 当前可用的助手角色（只暴露标识与展示名，<b>不含提示词</b>）。
     * 前端据此决定调用哪个 roleCode，避免把业务键写死在代码里。
     *
     * @param roleType 1-对话小助手 2-群聊助手
     */
    List<Map<String, Object>> listRoles(int roleType);

    /**
     * 流式输出建议 / 摘要。
     *
     * <p>所有失败都以 SSE 错误事件返回，而不是抛异常交给全局处理器：
     * 此时响应头已经是 {@code text/event-stream}，再改状态码前端也读不到。</p>
     *
     * @param username  当前登录用户
     * @param request   前端传来的结构化请求
     * @param cancelled 客户端是否已断开
     * @param sink      写出 SSE 片段
     */
    void streamAssist(String username,
                             AiAssistDTO request,
                             BooleanSupplier cancelled,
                             Consumer<String> sink);
}
