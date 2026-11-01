package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.service.PrivateMessageQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;

/**
 * 私聊消息控制器
 */
@RestController
@RequestMapping("/api/v1/private-messages")
@RequiredArgsConstructor
public class PrivateMessageController {
    private final PrivateMessageQueryService privateMessageQueryService;

    /**
     * 获取与指定联系人的聊天历史（分页）
     */
    @GetMapping("/history")
    @EncryptedApi
    public R<?> getChatHistory(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return R.ok(privateMessageQueryService.getChatHistory(username, contactId, page, size));
    }

    /**
     * 获取更早的历史消息（上拉加载）
     */
    @GetMapping("/history/older")
    @EncryptedApi
    public R<?> getOlderMessages(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime beforeTime,
            @RequestParam(required = false) Long lastDisplayedId,
            @RequestParam(defaultValue = "10") int size) {
        return R.ok(privateMessageQueryService.getOlderMessages(username, contactId, beforeTime, lastDisplayedId, size));
    }

    /**
     * 获取更新的消息（下拉刷新）
     */
    @GetMapping("/history/newer")
    @EncryptedApi
    public R<?> getNewerMessages(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime afterTime) {
        return R.ok(privateMessageQueryService.getNewerMessages(username, contactId, afterTime));
    }

    /**
     * 获取对话消息总数
     */
    @GetMapping("/history/count")
    @EncryptedApi
    public R<?> getConversationCount(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId) {
        return R.ok(privateMessageQueryService.getConversationCount(username, contactId));
    }

    /**
     * 获取未读消息计数（按联系人，返回 keyed by 用户名，前端直接使用）
     */
    @GetMapping("/unread-counts")
    @EncryptedApi
    public R<?> getUnreadCounts(@RequestHeader("X-Username") String username) {
        return R.ok(privateMessageQueryService.getUnreadCounts(username));
    }

    /**
     * 标记与某个联系人的会话未读清零
     */
    @PostMapping("/mark-all-as-read")
    @EncryptedApi
    public R<?> markAllAsRead(
            @RequestHeader("X-Username") String username,
            @RequestParam Long contactId) {
        return R.ok(privateMessageQueryService.markAllAsRead(username, contactId));
    }

    /**
     * 会话摘要批量接口：每个联系人返回最后一条消息
     * 会话列表的 lastMessage 预览由此填充
     */
    @GetMapping("/conversation-summaries")
    @EncryptedApi
    public R<?> conversationSummaries(@RequestHeader("X-Username") String username) {
        return R.ok(privateMessageQueryService.conversationSummaries(username));
    }

    /**
     * 一键已读：当前用户所有会话的未读清零
     */
    @PostMapping("/mark-all-read")
    @EncryptedApi
    public R<?> markAllRead(@RequestHeader("X-Username") String username) {
        return R.ok(privateMessageQueryService.markAllRead(username));
    }
}
