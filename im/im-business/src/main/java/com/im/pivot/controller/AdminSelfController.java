package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.R;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AdminAccountService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 当前登录管理员自身信息。
 */
@RestController
@RequestMapping("/api/admin")
@RequiredArgsConstructor
public class AdminSelfController {
    private final AdminAccountService adminAccountService;

    @GetMapping("/me")
    @EncryptedApi
    public R<AdminAccountService.Profile> me(@CurrentAdmin AdminPrincipal admin) {
        return R.ok(adminAccountService.profileOf(admin.username()));
    }
}
