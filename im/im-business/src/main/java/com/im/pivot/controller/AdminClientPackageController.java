package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.ClientPackageView;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.ClientPackageService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 管理后台：客户端安装包管理。
 */
@RestController
@RequestMapping("/api/admin/client-packages")
@RequiredArgsConstructor
public class AdminClientPackageController {

    private final ClientPackageService clientPackageService;

    @GetMapping
    public R<List<ClientPackageView>> list(@CurrentAdmin AdminPrincipal admin,
                                           @RequestParam(required = false) String channel) {
        return R.ok(clientPackageService.list(channel));
    }

    @PostMapping("/upload")
    public R<ClientPackageView> upload(@CurrentAdmin AdminPrincipal admin,
                                       @RequestParam String channel,
                                       @RequestParam String version,
                                       @RequestParam(required = false) String notes,
                                       @RequestParam("file") MultipartFile file) {
        return R.created("安装包上传成功", clientPackageService.upload(channel, version, notes, file));
    }

    @PostMapping("/delete")
    public R<Void> delete(@CurrentAdmin AdminPrincipal admin,
                          @RequestBody DeleteRequest body) {
        clientPackageService.delete(body == null ? null : body.id());
        return R.ok("安装包已删除", null);
    }

    public record DeleteRequest(Long id) {
    }
}
