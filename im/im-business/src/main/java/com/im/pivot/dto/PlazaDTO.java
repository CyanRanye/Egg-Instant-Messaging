package com.im.pivot.dto;

/**
 * 广场模块请求体集合。
 */
public final class PlazaDTO {

    private PlazaDTO() {
    }

    /**
     * 帖子列表查询。
     *
     * @param scope          square-广场（全站公开帖） friends-某位好友 mine-我的
     * @param targetUsername scope=friends 时必填，要查看的好友账户号
     * @param keyword        搜索词，匹配正文或昵称，可为空
     * @param page           页码，从 1 开始
     * @param size           每页条数
     */
    public record PostsQuery(String scope, String targetUsername, String keyword, Integer page, Integer size) {
    }

    /**
     * 单帖定位（详情 / 删除）。
     *
     * @param postId 帖子 ID
     */
    public record PostOp(Long postId) {
    }

    /**
     * 编辑帖子：只允许改正文与可见范围，媒体不在此接口重传。
     *
     * @param postId     帖子 ID
     * @param content    新正文，可为空（纯媒体帖）
     * @param visibility 新可见范围：1-公开 2-仅限好友 3-私密
     */
    public record PostUpdate(Long postId, String content, Integer visibility) {
    }

    /**
     * 留言列表查询。
     *
     * @param postId 帖子 ID
     * @param page   页码，从 1 开始
     * @param size   每页条数
     */
    public record CommentsQuery(Long postId, Integer page, Integer size) {
    }

    /**
     * 新增留言。
     *
     * @param postId  帖子 ID
     * @param content 留言内容
     */
    public record CommentCreate(Long postId, String content) {
    }
}
