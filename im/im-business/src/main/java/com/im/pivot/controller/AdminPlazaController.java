package com.im.pivot.controller;

import com.im.common.crypto.EncryptedApi;
import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.security.AdminPrincipal;
import com.im.pivot.security.CurrentAdmin;
import com.im.pivot.service.AdminPlazaService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 管理端广场管理接口。
 */
@RestController
@RequestMapping("/api/admin/plaza")
@RequiredArgsConstructor
public class AdminPlazaController {
    private final AdminPlazaService adminPlazaService;

    /**
     * 全平台广场帖子分页列表。
     * @param visibility 可见性筛选：不传=全部，1=公开，2=仅限好友，3=私密
     */
    @GetMapping("/posts")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getPosts(@CurrentAdmin AdminPrincipal admin,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int size,
                                                       @RequestParam(required = false) Integer visibility,
                                                       @RequestParam(required = false) String keyword) {
        return R.ok(adminPlazaService.listPostsForAdmin(admin.username(), page, size, visibility, keyword));
    }

    /** 帖子详情（正文、作者、发布时间、可见性、图片/语音地址） */
    @GetMapping("/post/{postId}")
    @EncryptedApi
    public R<Map<String, Object>> getPost(@CurrentAdmin AdminPrincipal admin,
                                          @PathVariable Long postId) {
        return R.ok(adminPlazaService.getPostForAdmin(admin.username(), postId));
    }

    /** 帖子留言分页 */
    @GetMapping("/post/{postId}/comments")
    @EncryptedApi
    public R<PageResult<Map<String, Object>>> getComments(@CurrentAdmin AdminPrincipal admin,
                                                          @PathVariable Long postId,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return R.ok(adminPlazaService.listCommentsForAdmin(admin.username(), postId, page, size));
    }

    /** 删除帖子（级联删留言 + 清理媒体文件） */
    @PostMapping("/post/delete/{postId}")
    @EncryptedApi
    public R<Map<String, Object>> deletePost(@CurrentAdmin AdminPrincipal admin,
                                             @PathVariable Long postId) {
        return R.ok(adminPlazaService.deletePostForAdmin(admin.username(), postId));
    }
}
