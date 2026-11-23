package com.im.pivot.dto;

/**
 * 平台公告模块请求体集合。
 */
public final class AnnouncementDTO {

    private AnnouncementDTO() {
    }

    /**
     * 公告分页查询。
     *
     * @param keyword 搜索词，匹配公告名称/标签/内容，可为空
     * @param tag     标签筛选，可为空
     * @param page    页码，从 1 开始
     * @param size    每页条数
     */
    public record Query(String keyword, String tag, Integer page, Integer size) {
    }

    /**
     * 新增公告：发布人取当前登录管理员，不接受前端传入。
     *
     * @param tag     公告标签
     * @param title   公告名称
     * @param content 公告内容
     */
    public record Create(String tag, String title, String content) {
    }

    /**
     * 修改公告。
     *
     * @param id      公告 ID
     * @param tag     公告标签
     * @param title   公告名称
     * @param content 公告内容
     */
    public record Update(Long id, String tag, String title, String content) {
    }

    /**
     * 单条公告定位（详情）。
     *
     * @param id 公告 ID
     */
    public record IdOp(Long id) {
    }
}
