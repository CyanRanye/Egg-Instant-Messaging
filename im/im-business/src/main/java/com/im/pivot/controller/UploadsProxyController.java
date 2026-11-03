package com.im.pivot.controller;

import com.im.pivot.service.UploadsProxyService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 对象存储模式下的 /uploads/** 回源控制器。
 * 前端仍使用 /uploads/... 地址，由 im-business 从对象存储读取并输出。
 */
@RestController
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "storage", name = "type", havingValue = "s3")
public class UploadsProxyController {
    private final UploadsProxyService uploadsProxyService;

    /**
     * 按请求 URI 从对象存储回源文件内容。
     *
     * <p>透传 Range 头，让视频/音频可以分段拉取（拖动进度条不重下整段）。</p>
     */
    @GetMapping("/uploads/**")
    public ResponseEntity<Resource> serve(
            HttpServletRequest request,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader) {
        return uploadsProxyService.serve(request.getRequestURI(), rangeHeader);
    }
}
