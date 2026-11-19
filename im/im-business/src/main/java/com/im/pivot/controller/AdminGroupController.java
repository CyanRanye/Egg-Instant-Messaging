package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AdminGroupService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import java.util.Map;

/**
 * 管理端群聊管理接口。
 */
@RestController
@RequestMapping("/api/admin/groups")
@RequiredArgsConstructor
public class AdminGroupController {
    private final AdminGroupService adminGroupService;

    /** 全平台群聊分页列表（群名/群主模糊搜索） */
    @GetMapping
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getGroups(@CurrentAdmin AdminPrincipal admin,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "20") int size,
                                                        @RequestParam(required = false) String keyword) {
        return R.ok(adminGroupService.listGroupsForAdmin(admin.username(), page, size, keyword));
    }

    /** 群聊详情：群主、人数、机器人开关等 */
    @GetMapping("/{groupId}")
    @EncryptedApi
    public R<Map<String, Object>> getGroupDetail(@CurrentAdmin AdminPrincipal admin,
                                                 @PathVariable Long groupId) {
        return R.ok(adminGroupService.getGroupDetailForAdmin(admin.username(), groupId));
    }

    /** 分页查看某群全部聊天消息（纯查库） */
    @GetMapping("/{groupId}/messages")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getGroupMessages(@CurrentAdmin AdminPrincipal admin,
                                                               @PathVariable Long groupId,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "20") int size) {
        return R.ok(adminGroupService.listGroupMessagesForAdmin(admin.username(), groupId, page, size));
    }

    /** 删除某群的一条消息 */
    @PostMapping("/{groupId}/messages/delete/{messageId}")
    @EncryptedApi
    public R<Void> deleteGroupMessage(@CurrentAdmin AdminPrincipal admin,
                                      @PathVariable Long groupId,
                                      @PathVariable Long messageId) {
        adminGroupService.deleteGroupMessageForAdmin(admin.username(), groupId, messageId);
        return R.ok("消息已删除", null);
    }

    /** 清空某群全部消息 */
    @PostMapping("/{groupId}/messages/clear")
    @EncryptedApi
    public R<Map<String, Object>> clearGroupMessages(@CurrentAdmin AdminPrincipal admin,
                                                     @PathVariable Long groupId) {
        long deleted = adminGroupService.clearGroupMessagesForAdmin(admin.username(), groupId);
        return R.ok("已清空 " + deleted + " 条消息", java.util.Collections.singletonMap("deleted", deleted));
    }

    /** 强制解散群聊：keepMessages=true 保留消息，false 分批删除全部消息 */
    @PostMapping("/{groupId}/disband")
    @EncryptedApi
    public R<Map<String, Object>> disbandGroup(@CurrentAdmin AdminPrincipal admin,
                                               @PathVariable Long groupId,
                                               @RequestParam(defaultValue = "true") boolean keepMessages) {
        return R.ok(adminGroupService.disbandGroupForAdmin(admin.username(), groupId, keepMessages));
    }
}
