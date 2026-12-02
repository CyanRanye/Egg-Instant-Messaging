package com.im.pivot.controller;

import com.im.common.result.R;
import com.im.pivot.dto.ClientPackageView;
import com.im.pivot.entity.ClientPackage;
import com.im.pivot.service.ClientPackageService;
import com.im.pivot.storage.StoredObject;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * 客户端安装包下载控制器（公开接口，网关白名单放行）
 */
@RestController
@RequiredArgsConstructor
public class ClientPackageDownloadController {
    private final ClientPackageService clientPackageService;

    /**
     * 最新安装包元数据，官网首页展示版本、大小与下载地址。
     */
    @GetMapping("/api/public/client-packages/latest")
    public R<ClientPackageView> latest(@RequestParam(defaultValue = "PC") String channel) {
        return R.ok(clientPackageService.latest(channel));
    }

    /**
     * 下载安装包：优先按 id 精确下载，未传 id 时下载该渠道最新版本。
     */
    @GetMapping("/api/public/client-packages/download")
    public ResponseEntity<Resource> download(@RequestParam(required = false) Long id,
                                             @RequestParam(required = false) String channel) {
        return stream(clientPackageService.findForDownload(id, channel));
    }

    private ResponseEntity<Resource> stream(ClientPackage item) {
        StoredObject object = clientPackageService.open(item);
        String filename = item.getFileName();
        String encodedFilename = URLEncoder.encode(filename, StandardCharsets.UTF_8)
                .replaceAll("\\+", "%20");
        String fallbackName = filename.replaceAll("[^\\x00-\\x7F]", "_");
        MediaType contentType = "APP".equalsIgnoreCase(item.getChannel())
                ? MediaType.parseMediaType("application/vnd.android.package-archive")
                : MediaType.APPLICATION_OCTET_STREAM;

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(contentType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + fallbackName + "\"; filename*=UTF-8''" + encodedFilename);
        if (object.size() >= 0) {
            builder.contentLength(object.size());
        }
        return builder.body(object.toResource());
    }
}
