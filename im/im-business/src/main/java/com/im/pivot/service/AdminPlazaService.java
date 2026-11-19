package com.im.pivot.service;

import com.im.common.result.PageResult;
import java.util.Map;

/**
 * 管理端广场管理服务
 */
public interface AdminPlazaService {

    /**
     * 管理端：全平台广场帖子分页列表。
     *
     * @param visibility 可见性筛选：null=全部，1=公开，2=仅限好友，3=私密
     * @param keyword    正文/作者模糊搜索，可空
     */
    PageResult<Map<String, Object>> listPostsForAdmin(String operator, int page, int size,
                                                      Integer visibility, String keyword);

    /**
     * 管理端：帖子详情（正文、作者、发布时间、可见性等，含图片/语音）。
     * 管理员不受可见性限制，可查看全部帖子。
     */
    Map<String, Object> getPostForAdmin(String operator, Long postId);

    /**
     * 管理端：帖子留言分页（管理员不受可见性限制）。
     */
    PageResult<Map<String, Object>> listCommentsForAdmin(String operator, Long postId, int page, int size);

    /**
     * 管理端：删除帖子（绕过"仅作者本人"校验），级联删除留言并清理图片/语音对象存储。
     */
    Map<String, Object> deletePostForAdmin(String operator, Long postId);
}
