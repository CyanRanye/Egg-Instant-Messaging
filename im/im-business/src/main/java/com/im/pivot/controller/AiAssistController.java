package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.AiAssistDTO;
import com.im.pivot.entity.AiRole;
import com.im.pivot.repository.AiRoleRepository;
import com.im.pivot.security.SseRequestAuthenticator;
import com.im.pivot.service.AiAssistService;
import com.im.pivot.util.SseStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 对话小助手接口（用户侧）。
 *
 * <p>路径挂在 {@code /api/ai/**} 下，网关的 ai_route 限流规则（20 次/秒）
 * 与鉴权链路直接复用，不需要新增路由。</p>
 */
@Slf4j
@RestController
@RequestMapping("/api/ai/assist")
@RequiredArgsConstructor
public class AiAssistController {

    private final AiAssistService aiAssistService;
    private final AiRoleRepository aiRoleRepository;
    private final SseRequestAuthenticator authenticator;

    /**
     * 流式生成回复建议。
     */
    @PostMapping("/stream")
    public void stream(@RequestBody AiAssistDTO body,
                       HttpServletRequest httpRequest,
                       HttpServletResponse response) throws IOException {
        String username = authenticator.authenticate(httpRequest);
        if (username == null) {
            // 必须在写响应体之前把 401 吐出来，否则前端看到的是 200 + 空流
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            return;
        }

        try (SseStream out = SseStream.open(response)) {
            aiAssistService.streamAssist(username, body, out::clientGone, out::write);
        }
    }

    /**
     * 当前可用的助手角色（只暴露标识与展示名，<b>不含提示词</b>）。
     * 前端据此决定调用哪个 roleCode，避免把业务键写死在代码里。
     */
    @GetMapping("/roles")
    public R<List<Map<String, Object>>> roles(@RequestParam(defaultValue = "1") int roleType,
                                              HttpServletRequest httpRequest) {
        if (authenticator.authenticate(httpRequest) == null) {
            return R.unauthorized("未认证");
        }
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
            return R.ok(data);
        } catch (Exception e) {
            // 最常见的原因是 ai_role 表还没建（本项目 ddl-auto=none）。
            // 这里必须把原因说清楚：否则前端只能显示「没有可用角色」，排查方向会被带到角色配置上去。
            log.error("[AI小助手] 查询角色失败，roleType={}", roleType, e);
            return R.fail("AI 角色表不可用，请先执行 im.sql 中的 ai_role 建表与初始数据");
        }
    }
}
