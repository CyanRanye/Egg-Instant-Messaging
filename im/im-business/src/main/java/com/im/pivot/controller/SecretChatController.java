package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.SecretChatPreferenceService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 密聊偏好接口。
 *
 * <p>接收模式（none/friends/all）与接收弹窗（popup/silent）存 Redis，跨设备一致。
 * 前端切换「不接收任何密聊」时除写偏好外还会断开常驻密聊 WSS；服务端发起阶段
 * 会再次校验该偏好，双端一致。</p>
 */
@RestController
@RequestMapping("/api/v1/secret-chat")
@RequiredArgsConstructor
public class SecretChatController {

    private final SecretChatPreferenceService preferenceService;

    /** 读取当前用户的密聊偏好 */
    @GetMapping("/preferences")
    public R<?> get(@RequestHeader("X-Username") String username) {
        SecretChatPreferenceService.Pref pref = preferenceService.get(username);
        return R.ok(Map.of("receiveMode", pref.receiveMode(), "popupMode", pref.popupMode()));
    }

    /** 保存当前用户的密聊偏好 */
    @PostMapping("/preferences")
    public R<?> save(@RequestHeader("X-Username") String username,
                     @RequestBody Map<String, Object> body) {
        Object receiveMode = body.get("receiveMode");
        Object popupMode = body.get("popupMode");
        if (receiveMode == null || popupMode == null) {
            return R.fail("参数不完整");
        }
        preferenceService.save(username, receiveMode.toString(), popupMode.toString());
        SecretChatPreferenceService.Pref pref = preferenceService.get(username);
        return R.ok(Map.of("receiveMode", pref.receiveMode(), "popupMode", pref.popupMode()));
    }
}
