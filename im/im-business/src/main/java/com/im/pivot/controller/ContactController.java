package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.crypto.EncryptedRequestBody;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.dto.ContactRequest;
import com.im.pivot.service.ContactService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import javax.validation.Valid;
import java.util.Map;

/**
 * 联系人控制器
 *
 * <p>只负责接参与参数校验，业务逻辑（好友关系、黑名单、在线状态聚合）在 {@link ContactService}。</p>
 */
@RestController
@RequestMapping("/api/v1/contacts")
@RequiredArgsConstructor
public class ContactController {
    private final ContactService contactService;

    /**
     * 获取联系人列表（分页）
     *
     * 请求体 { page?, size?, keyword? }，三项都可省略：
     * 省略时不传 body 也可（RemoteControl 等调用方直接 POST 无 body）。
     */
    @PostMapping("/list")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getContactList(
            @RequestHeader("X-Username") String username,
            @RequestBody(required = false) ContactRequest request) {
        return R.ok(contactService.getContactList(username, request));
    }

    /**
     * 获取好友请求列表
     */
    @PostMapping("/request-list")
    @EncryptedApi
    public R<?> getFriendRequestList(@RequestHeader("X-Username") String username) {
        return R.ok(contactService.getFriendRequestList(username));
    }

    /**
     * 发送好友请求(黑名单检测)
     */
    @PostMapping("/send-request")
    @EncryptedRequestBody
    public R<?> sendFriendRequest(
            @RequestHeader("X-Username") String fromUsername,
            @Valid @RequestBody ContactRequest request) {
        return R.ok(contactService.sendFriendRequest(fromUsername, request));
    }

    /**
     * 处理好友请求
     */
    @PostMapping("/handle-request")
    @EncryptedApi
    public R<Map<String, Object>> handleFriendRequest(
            @RequestHeader("X-Username") String username,
            @Valid @RequestBody ContactRequest request) {
        return R.ok(contactService.handleFriendRequest(username, request));
    }

    /**
     * 删除联系人
     */
    @PostMapping("/delete")
    @EncryptedRequestBody
    public R<?> deleteContact(
            @RequestHeader("X-Username") String username,
            @Valid @RequestBody ContactRequest request) {
        return R.ok(contactService.deleteContact(username, request));
    }

    /**
     * 搜索用户
     * 语义：按账户号或昵称模糊搜索全部用户，包含已是好友的人。
     */
    @PostMapping("/search")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> searchUsers(
            @RequestHeader("X-Username") String currentUser,
            @Valid @RequestBody ContactRequest request) {
        return R.ok(contactService.searchUsers(currentUser, request));
    }

    /**
     * 拉黑用户
     */
    @PostMapping("/block")
    @EncryptedRequestBody
    public R<?> blockUser(
            @RequestHeader("X-Username") String currentUser,
            @Valid @RequestBody ContactRequest request) {
        return R.ok(contactService.blockUser(currentUser, request));
    }

    /**
     * 解除拉黑
     */
    @PostMapping("/unblock")
    @EncryptedRequestBody
    public R<?> unblockUser(
            @RequestHeader("X-Username") String currentUser,
            @Valid @RequestBody ContactRequest request) {
        return R.ok(contactService.unblockUser(currentUser, request));
    }

    /**
     * 获取黑名单列表
     */
    @PostMapping("/blacklist")
    @EncryptedApi
    public R<?> getBlacklist(@RequestHeader("X-Username") String currentUser) {
        return R.ok(contactService.getBlacklist(currentUser));
    }
}
