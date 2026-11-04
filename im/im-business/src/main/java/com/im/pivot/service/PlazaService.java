package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.dto.PlazaDTO;
import org.springframework.web.multipart.MultipartFile;
import java.util.*;

/**
 * 广场服务
 */
public interface PlazaService {
    /**
     * 帖子分页列表
     */
    PageResult<Map<String, Object>> listPosts(String viewer, PlazaDTO.PostsQuery query);

    /** 帖子详情（可见性校验与列表一致） */
    Map<String, Object> getPost(String viewer, Long postId);

    /**
     * 发布帖子。
     *
     * <p>图片最多 9 张（九宫格），语音仅 1 条，二者不能同时上传；
     * 文件统一走对象存储 {@code post/} 前缀。</p>
     *
     * @param clientIp 客户端真实 IP（属地解析用，由控制器从请求中取）
     */
    Map<String, Object> publishPost(String username,
                                           String content,
                                           Integer visibility,
                                           Integer voiceDuration,
                                           MultipartFile[] images,
                                           MultipartFile voice,
                                           String clientIp);

    /** 编辑帖子：正文与可见范围可改，图片/语音保持不变 */
    Map<String, Object> updatePost(String username, PlazaDTO.PostUpdate payload);

    /** 删除帖子：留言随帖子一并删除，图片与语音一起清理 */
    Map<String, Object> deletePost(String username, Long postId);

    /** 留言分页（按时间正序，先发的在前） */
    PageResult<Map<String, Object>> listComments(String viewer, PlazaDTO.CommentsQuery query);

    /**
     * 新增留言：留言人昵称、头像、IP 属地一次落库，返回值可直接插入前端列表。
     *
     * @param clientIp 客户端真实 IP（属地解析用）
     */
    Map<String, Object> addComment(String username, PlazaDTO.CommentCreate payload, String clientIp);
}
