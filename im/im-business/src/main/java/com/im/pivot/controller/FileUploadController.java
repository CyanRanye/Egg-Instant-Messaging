package com.im.pivot.controller;

import com.im.pivot.service.FileUploadService;
import com.im.pivot.service.FileUploadService.ChatUploadResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import java.util.HashMap;
import java.util.Map;

/**
 * 文件上传控制器
 */
@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileUploadController {
    private final FileUploadService fileUploadService;

    /**
     * 上传聊天图片
     */
    @PostMapping("/upload-chat-image")
    public ResponseEntity<?> uploadChatImage(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {
        return toResponse(fileUploadService.uploadChatImage(file));
    }

    /**
     * 上传举报证据图片（固定落 /uploads/report/...）
     */
    @PostMapping("/upload-report-image")
    public ResponseEntity<?> uploadReportImage(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {
        return toResponse(fileUploadService.uploadReportImage(file));
    }

    /**
     * 上传私聊语音消息（仅 mp3，浏览器端已用 lamejs 编码）
     */
    @PostMapping("/upload-chat-voice")
    public ResponseEntity<?> uploadChatVoice(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {
        return toResponse(fileUploadService.uploadChatVoice(file));
    }

    /**
     * 上传聊天视频消息
     */
    @PostMapping("/upload-chat-video")
    public ResponseEntity<?> uploadChatVideo(
            @RequestHeader("X-Username") String username,
            @RequestParam("file") MultipartFile file) {
        return toResponse(fileUploadService.uploadChatVideo(file));
    }

    /**
     * 把上传结果组装成 HTTP 响应：成功 200 + {success,path}，失败 500 + {success,error,detail?}
     */
    private ResponseEntity<?> toResponse(ChatUploadResult result) {
        Map<String, Object> body = new HashMap<>();
        if (result.success()) {
            body.put("success", true);
            body.put("path", result.path());
            return ResponseEntity.ok(body);
        }
        body.put("success", false);
        body.put("error", result.error());
        if (result.detail() != null) {
            body.put("detail", result.detail());
        }
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }
}
