package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.service.GroupChatService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 群聊控制器
 */
@RestController
@RequestMapping("/api/group-chat")
@RequiredArgsConstructor
public class GroupChatController {
    private final GroupChatService groupChatService;

    /**
     * 获取用户群聊列表摘要（分页）
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数
     * @param keyword 群名关键字，可为空
     */
    @GetMapping("/summary")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getGroupChatSummary(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        return R.ok(groupChatService.getGroupChatSummary(username, page, size, keyword));
    }

    /**
     * 分页获取群聊历史消息（最新的在前）
     */
    @GetMapping("/history/{groupId}")
    @EncryptedApi
    public R<Map<String, Object>> getGroupChatHistory(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        return R.ok(groupChatService.getGroupChatHistory(username, groupId, page, size));
    }

    /**
     * 获取更早的消息记录（上拉加载）
     */
    @GetMapping("/history/{groupId}/older")
    @EncryptedApi
    public R<Map<String, Object>> getOlderMessages(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime beforeTime,
            @RequestParam(required = false) Long lastDisplayedId,
            @RequestParam(defaultValue = "10") int size) {
        return R.ok(groupChatService.getOlderMessages(username, groupId, beforeTime, lastDisplayedId, size));
    }

    /**
     * 获取更新的消息（下拉刷新）
     */
    @GetMapping("/history/{groupId}/newer")
    @EncryptedApi
    public R<Map<String, Object>> getNewerMessages(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime afterTime) {
        return R.ok(groupChatService.getNewerMessages(username, groupId, afterTime));
    }

    /**
     * 获取群聊消息总数
     */
    @GetMapping("/history/{groupId}/count")
    @EncryptedApi
    public R<Map<String, Object>> getCount(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {
        return R.ok(groupChatService.getCount(username, groupId));
    }
}
