package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.dto.PlazaDTO;
import com.im.pivot.service.PlazaService;
import com.im.pivot.util.IpUtils;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import java.util.Map;

/**
 * 广场控制器
 */
@RestController
@RequestMapping("/api/plaza")
@RequiredArgsConstructor
public class PlazaController {

    private final PlazaService plazaService;

    /**
     * 帖子列表（分页）：scope=square 广场 / friends 某位好友 / mine 我的
     */
    @PostMapping("/posts")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> listPosts(
            @RequestHeader("X-Username") String viewer,
            @RequestBody(required = false) PlazaDTO.PostsQuery query) {
        return R.ok(plazaService.listPosts(viewer, query));
    }

    /**
     * 帖子详情（按可见范围鉴权）
     */
    @PostMapping("/post/detail")
    @EncryptedApi
    public R<Map<String, Object>> postDetail(
            @RequestHeader("X-Username") String viewer,
            @RequestBody(required = false) PlazaDTO.PostOp payload) {
        return R.ok(plazaService.getPost(viewer, payload == null ? null : payload.postId()));
    }

    /**
     * 发布帖子（multipart）：图片最多 9 张、语音仅 1 条、二者互斥
     */
    @PostMapping("/post/publish")
    public R<Map<String, Object>> publishPost(
            @RequestHeader("X-Username") String username,
            @RequestParam(value = "content", required = false) String content,
            @RequestParam(value = "visibility", defaultValue = "1") Integer visibility,
            @RequestParam(value = "voiceDuration", defaultValue = "0") Integer voiceDuration,
            @RequestParam(value = "images", required = false) MultipartFile[] images,
            @RequestParam(value = "voice", required = false) MultipartFile voice,
            HttpServletRequest httpRequest) {
        return R.ok(plazaService.publishPost(username, content, visibility, voiceDuration,
                images, voice, IpUtils.getClientIp(httpRequest)));
    }

    /**
     * 编辑帖子：正文与可见范围可改，媒体不重传
     */
    @PostMapping("/post/update")
    @EncryptedApi
    public R<Map<String, Object>> updatePost(
            @RequestHeader("X-Username") String username,
            @RequestBody(required = false) PlazaDTO.PostUpdate payload) {
        return R.ok(plazaService.updatePost(username, payload));
    }

    /**
     * 删除帖子：级联删除该帖全部留言，并清理图片/语音对象
     */
    @PostMapping("/post/delete")
    @EncryptedApi
    public R<Map<String, Object>> deletePost(
            @RequestHeader("X-Username") String username,
            @RequestBody(required = false) PlazaDTO.PostOp payload) {
        return R.ok(plazaService.deletePost(username, payload == null ? null : payload.postId()));
    }

    /**
     * 留言列表（分页，按时间正序）
     */
    @PostMapping("/comments")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> listComments(
            @RequestHeader("X-Username") String viewer,
            @RequestBody(required = false) PlazaDTO.CommentsQuery query) {
        return R.ok(plazaService.listComments(viewer, query));
    }

    /**
     * 新增留言：落库即带昵称、头像、IP 属地
     */
    @PostMapping("/comment")
    @EncryptedApi
    public R<Map<String, Object>> addComment(
            @RequestHeader("X-Username") String username,
            @RequestBody(required = false) PlazaDTO.CommentCreate payload,
            HttpServletRequest httpRequest) {
        return R.ok(plazaService.addComment(username, payload, IpUtils.getClientIp(httpRequest)));
    }
}
