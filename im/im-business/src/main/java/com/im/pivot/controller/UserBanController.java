package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.UserBan;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.UserBanService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

/**
 * 管理端用户封禁记录接口。
 */
@RestController
@RequestMapping("/api/admin/bans")
@RequiredArgsConstructor
public class UserBanController {
    private final UserBanService userBanService;

    /**
     * 分页查询封禁记录；userId 可选，用于查单个用户。
     */
    @GetMapping
    @EncryptedApi
    public R<PageResult<UserBan>> getBans(@CurrentAdmin AdminPrincipal admin,
                                          @RequestParam(required = false) Long userId,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "10") int size) {
        return R.ok(userBanService.getBans(userId, page, size));
    }

    /**
     * 人工解除封禁
     */
    @PostMapping("/unban/{userId}")
    @EncryptedApi
    public R<?> unbanUser(@PathVariable Long userId, @CurrentAdmin AdminPrincipal admin) {
        return userBanService.unbanUser(userId)
                ? R.ok("解封成功")
                : R.badRequest("该用户当前没有有效封禁记录");
    }
}
