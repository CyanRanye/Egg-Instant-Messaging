package com.im.pivot.service;

import com.im.pivot.config.ModelConfig;
import com.im.pivot.dto.AiAssistDTO;
import com.im.pivot.entity.AiRole;
import com.im.pivot.handler.GlobalExceptionHandler.ServerErrorException;
import com.im.pivot.repository.AiRoleRepository;
import com.im.pivot.util.SseChunks;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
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
@Slf4j
@Service
@RequiredArgsConstructor
public class AiAssistService {

    /** 提问长度上限；再长就不是「我该怎么回」而是让模型读文章了 */
    private static final int MAX_QUESTION_LENGTH = 500;

    private static final double DEFAULT_TEMPERATURE = 0.4;

    private final AiRoleRegistry roleRegistry;
    private final AiPromptAssembler promptAssembler;
    private final ArkStreamClient arkStreamClient;
    private final SseChunks sse;
    private final AiRoleRepository aiRoleRepository;

    /**
     * 当前可用的助手角色（只暴露标识与展示名，<b>不含提示词</b>）。
     * 前端据此决定调用哪个 roleCode，避免把业务键写死在代码里。
     *
     * @param roleType 1-对话小助手 2-群聊助手
     */
    public List<Map<String, Object>> listRoles(int roleType) {
        try {
            List<Map<String, Object>> data = new ArrayList<>();
            for (AiRole role : aiRoleRepository.findAllByStatusOrderByIdAsc(AiRole.STATUS_ENABLED)) {
                if (!Integer.valueOf(roleType).equals(role.getRoleType())) {
                    continue;
                }
                Map<String, Object> item = new LinkedHashMap<>(2);
                item.put("roleCode", role.getRoleCode());
                item.put("roleName", role.getRoleName());
                data.add(item);
            }
            return data;
        } catch (Exception e) {
            log.error("[AI小助手] 查询角色失败，roleType={}", roleType, e);
            throw new ServerErrorException("AI 角色表不可用，请先执行 im.sql 中的 ai_role 建表与初始数据");
        }
    }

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
    public void streamAssist(String username,
                             AiAssistDTO request,
                             BooleanSupplier cancelled,
                             Consumer<String> sink) {

        if (request == null || request.roleCode() == null || request.roleCode().isBlank()) {
            sink.accept(sse.error("缺少角色标识"));
            return;
        }
        AiRole role = roleRegistry.findEnabled(request.roleCode()).orElse(null);
        if (role == null) {
            sink.accept(sse.error("该助手不存在或已停用"));
            return;
        }
        boolean group = Integer.valueOf(AiRole.TYPE_GROUP).equals(role.getRoleType());

        String question = request.question() == null ? "" : request.question().trim();
        /**
         * 私聊必须带提问（「不知道该不该问就先后悔」没有意义）；
         * 群聊允许留空——「一键看重点」不该逼用户先想一个问句
         */
        if (question.isEmpty() && !group) {
            sink.accept(sse.error("请先写下你想问的问题"));
            return;
        }
        if (question.length() > MAX_QUESTION_LENGTH) {
            sink.accept(sse.error("提问请控制在 " + MAX_QUESTION_LENGTH + " 字以内"));
            return;
        }

        ModelConfig config = arkStreamClient.resolve(role.getModelName());
        if (config == null) {
            /**
             * 配置错误属于运维问题，日志里留足线索，但不把模型细节抛给用户
             */
            log.error("[AI助手] 角色配置的模型不存在: roleCode={}, modelName={}",
                    role.getRoleCode(), role.getModelName());
            sink.accept(sse.error("该助手配置的模型暂不可用，请联系管理员"));
            return;
        }

        AiPromptAssembler.AssembledPrompt prompt =
                promptAssembler.assemble(role, request, question, username);

        /**
         * 只记规模与角色，不落任何聊天内容——这类日志本身就是隐私泄露面
         */
        log.info("[AI助手] user={}, role={}, group={}, model={}, windowSize={}, used={}",
                username, role.getRoleCode(), group, role.getModelName(),
                request.windowSize(), prompt.usedCount());

        arkStreamClient.stream(
                config,
                prompt.messages(),
                role.getTemperature() == null ? DEFAULT_TEMPERATURE : role.getTemperature(),
                role.getMaxTokens(),
                cancelled,
                delta -> sink.accept(sse.delta(delta)),
                error -> sink.accept(sse.error(error)),
                () -> sink.accept(sse.end()));
    }
}
