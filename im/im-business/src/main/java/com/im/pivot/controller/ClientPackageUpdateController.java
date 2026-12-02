package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.UpdateCheckResult;
import com.im.pivot.service.ClientPackageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 客户端检查更新接口
 */
@RestController
@RequestMapping("/api/client-package")
@RequiredArgsConstructor
public class ClientPackageUpdateController {
    private final ClientPackageService clientPackageService;

    /**
     * @param version 客户端当前版本号
     * @param channel PC 或 APP
     */
    @GetMapping("/update/check")
    public R<UpdateCheckResult> check(@RequestParam String version,
                                      @RequestParam String channel) {
        return R.ok(clientPackageService.checkUpdate(channel, version));
    }
}
