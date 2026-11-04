package com.im.pivot.service;

import org.springframework.web.multipart.MultipartFile;

/**
 * 文件上传服务
 * 统一走对象存储，图片落 {chat-images/}、语音落 {chat-mp3/}、
 * 视频落 {chat-mp4/}，对外地址是 {/uploads/...}
 * 本服务只负责校验与落库，返回 {ChatUploadResult}；
 * 具体 HTTP 状态与响应体由 Controller 组装
 */
public interface FileUploadService {
    /**
     * 上传结果：成功时带 path，失败时带 error / detail
     */
    record ChatUploadResult(boolean success, String path, String error, String detail) {
        /**
         * 成功结果：携带对象存储相对路径
         */
        public static ChatUploadResult ok(String path) {
            return new ChatUploadResult(true, path, null, null);
        }

        /**
         * 失败结果：只带错误文案
         */
        public static ChatUploadResult fail(String error) {
            return new ChatUploadResult(false, null, error, null);
        }

        /**
         * 失败结果：带错误文案与详情
         */
        public static ChatUploadResult fail(String error, String detail) {
            return new ChatUploadResult(false, null, error, detail);
        }
    }

    /**
     * 上传聊天图片
     */
    ChatUploadResult uploadChatImage(MultipartFile file);

    /**
     * 上传举报证据图片。
     *
     * <p>固定落对象存储的 {@code report/} 前缀，对外地址为 {@code /uploads/report/...}。</p>
     */
    ChatUploadResult uploadReportImage(MultipartFile file);

    /**
     * 上传私聊语音消息。
     *
     * <p>前端固定用 lamejs 在浏览器里编码成 MP3 再上传，所以这里只接受 mp3：
     * 不做服务端转码（镜像里没有 ffmpeg，也不该为 60 秒语音引入外部依赖）。</p>
     */
    ChatUploadResult uploadChatVoice(MultipartFile file);

    /**
     * 上传聊天视频消息。
     *
     * <p>只接受 mp4：前端不做转码（浏览器里把 webm/mov 转 mp4 不现实，镜像里也没有 ffmpeg），
     * 所以非 mp4 一律在上传阶段挡掉，避免群里出现谁都播不了的附件。</p>
     */
    ChatUploadResult uploadChatVideo(MultipartFile file);
}
