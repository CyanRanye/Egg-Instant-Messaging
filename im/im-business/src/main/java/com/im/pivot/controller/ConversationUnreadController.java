package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.service.ConversationUnreadService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 私聊会话未读查询接口。
 */
@RestController
@RequestMapping("/api/v1/conversation-unread")
@RequiredArgsConstructor
public class ConversationUnreadController {

    private final ConversationUnreadService conversationUnreadService;

    /** 当前用户还有未读的会话列表，按未读数降序 */
    @GetMapping
    public R<?> list(@RequestHeader("X-Username") String username) {
        return R.ok(conversationUnreadService.listByUsername(username));
    }

    /** 当前用户总未读 */
    @GetMapping("/total")
    public R<?> total(@RequestHeader("X-Username") String username) {
        return R.ok(Map.of("total", conversationUnreadService.totalByUsername(username)));
    }
}
