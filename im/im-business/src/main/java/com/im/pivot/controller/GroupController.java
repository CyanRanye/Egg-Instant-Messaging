package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.service.GroupBotService;
import com.im.pivot.service.GroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

/**
 * 群聊控制器
 * 提供群聊相关的API接口
 */
@RestController
@RequestMapping("/api/groups")
@RequiredArgsConstructor
public class GroupController {
    private final GroupService groupService;
    private final GroupBotService groupBotService;

    /**
     * 获取用户加入的所有群聊（分页）
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数，上限 50
     * @param keyword 群名关键字，可为空
     */
    @GetMapping("/my-groups")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getMyGroups(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        return R.ok(groupService.getMyGroups(username, page, size, keyword));
    }

    /**
     * 获取用户管理的群聊（分页，参数同上）
     */
    @GetMapping("/managed-groups")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getManagedGroups(
            @RequestHeader("X-Username") String username,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        return R.ok(groupService.getManagedGroups(username, page, size, keyword));
    }

    /**
     * 创建群聊
     */
    @PostMapping
    @EncryptedApi
    public R<Map<String, Object>> createGroup(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Object> request) {
        return R.created(groupService.createGroup(username, request));
    }

    /**
     * 群头像上传：仅群主可操作。
     */
    @PostMapping(value = "/{groupId}/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public R<Map<String, Object>> uploadGroupAvatar(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestParam("file") MultipartFile file) {
        return R.ok(groupService.uploadGroupAvatar(username, groupId, file));
    }

    /**
     * 修改群信息（当前开放群聊介绍，仅群主可改）。
     */
    @PostMapping("/{groupId}/info")
    @EncryptedApi
    public R<Map<String, Object>> updateGroupInfo(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestBody Map<String, Object> request) {
        return R.ok(groupService.updateGroupInfo(username, groupId, request));
    }

    /**
     * 搜索群聊
     */
    @GetMapping("/search")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> searchGroups(
            @RequestParam String query,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return R.ok(groupService.searchGroups(query, page, size));
    }

    /**
     * 申请加入群聊
     */
    @PostMapping("/join-request")
    @EncryptedApi
    public R<Map<String, Object>> requestJoinGroup(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Long> request) {
        return R.ok(groupService.requestJoinGroup(username, request.get("groupId")));
    }

    /**
     * 获取我的申请列表
     */
    @GetMapping("/my-requests")
    @EncryptedApi
    public R<List<Map<String, Object>>> getMyRequests(@RequestHeader("X-Username") String username) {
        return R.ok(groupService.getMyRequests(username));
    }

    /**
     * 获取待处理的申请列表（我管理的群聊）
     */
    @GetMapping("/pending-requests")
    @EncryptedApi
    public R<List<Map<String, Object>>> getPendingRequests(@RequestHeader("X-Username") String username) {
        return R.ok(groupService.getPendingRequests(username));
    }

    /**
     * 处理加入申请
     */
    @PostMapping("/handle-request")
    @EncryptedApi
    public R<Map<String, Object>> handleJoinRequest(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Object> request) {
        return R.ok(groupService.handleJoinRequest(username, request));
    }

    /**
     * 取消加入申请
     */
    @PostMapping("/cancel-request")
    @EncryptedApi
    public R<Map<String, Object>> cancelJoinRequest(
            @RequestHeader("X-Username") String username,
            @RequestBody Map<String, Long> request) {
        return R.ok(groupService.cancelJoinRequest(username, request.get("requestId")));
    }

    /**
     * 获取群成员（分页）。
     *
     * @param page    页码，从 1 开始
     * @param size    每页条数，上限 50
     * @param keyword 用户名关键字，可为空
     */
    @GetMapping("/{groupId}/members")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getGroupMembers(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(required = false) String keyword) {
        return R.ok(groupService.getGroupMembers(username, groupId, page, size, keyword));
    }

    /**
     * 踢出群成员
     */
    @PostMapping("/{groupId}/kick")
    @EncryptedApi
    public R<Map<String, Object>> kickMember(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId,
            @RequestBody Map<String, String> request) {
        return R.ok(groupService.kickMember(username, groupId, request.get("username")));
    }

    /**
     * 退出群聊
     */
    @PostMapping("/{groupId}/leave")
    @EncryptedApi
    public R<Map<String, Object>> leaveGroup(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {
        return R.ok(groupService.leaveGroup(username, groupId));
    }

    /**
     * 群聊小悠的可用状态（群设置页与召唤按钮的渲染依据，任何群成员可查）。
     */
    @GetMapping("/{groupId}/ai-bot")
    @EncryptedApi
    public R<Map<String, Object>> getBotStatus(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {
        return R.ok(groupBotService.status(username, groupId));
    }

    /**
     * 开启（或重新开启）小悠：仅群主，且需角色处于启用、群人数达标。
     */
    @PostMapping("/{groupId}/ai-bot")
    @EncryptedApi
    public R<Map<String, Object>> enableBot(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {
        return R.ok("小悠已开启", groupBotService.enable(username, groupId));
    }

    /**
     * 移除小悠：仅群主。管理员停用角色后仍可调用，避免留下无法清理的绑定。
     */
    @PostMapping("/{groupId}/ai-bot/remove")
    @EncryptedApi
    public R<Map<String, Object>> removeBot(
            @RequestHeader("X-Username") String username,
            @PathVariable Long groupId) {
        return R.ok("小悠已移除", groupBotService.remove(username, groupId));
    }
}
