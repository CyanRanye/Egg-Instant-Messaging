package com.im.pivot.service;

import org.springframework.core.io.Resource;
import org.springframework.http.ResponseEntity;

/**
 * 对象存储模式下的 /uploads/** 回源服务。
 * 前端仍使用 /uploads/... 地址，由 im-business 从对象存储读取并输出。
 *
 * <p>支持单段 HTTP Range：视频/音频播放器拖动进度条时会带 {@code Range: bytes=...}，
 * 不回 206 的话浏览器只能整段重下，长视频体验会明显劣化。</p>
 */
public interface UploadsProxyService {
    /**
     * 按请求路径回源对象存储（无 Range 时返回完整内容）。
     *
     * @param uri 原始请求 URI（形如 /uploads/xxx/yyy.png）
     */
    ResponseEntity<Resource> serve(String uri);

    /**
     * 按请求路径回源对象存储。
     *
     * @param uri         原始请求 URI（形如 /uploads/xxx/yyy.png）
     * @param rangeHeader Range 请求头，可为空
     * @return 200 完整内容 / 206 片段 / 416 区间不满足 / 404 对象不存在
     */
    ResponseEntity<Resource> serve(String uri, String rangeHeader);
}
