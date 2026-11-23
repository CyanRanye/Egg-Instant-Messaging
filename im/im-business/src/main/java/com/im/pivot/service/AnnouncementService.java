package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.dto.AnnouncementDTO;
import com.im.pivot.entity.Announcement;

/**
 * 平台公告服务。
 *
 * <p>管理端与用户端共用同一份查询/写入逻辑，但对外暴露的 Controller 完全独立：
 * 用户端只有只读接口，管理端才有增删改接口。</p>
 *
 * <p>分页参数统一使用 Spring Data 的 0 基页码；1 基页码由 Controller 负责转换。</p>
 */
public interface AnnouncementService {

    /** 分页查询公告（按发布时间倒序）。 */
    PageResult<Announcement> page(String tag, String keyword, int page, int size);

    /** 按 ID 查询公告，不存在时抛 NotFoundException。 */
    Announcement get(Long id);

    /** 新增公告，publisher 取当前管理员账户号。 */
    Announcement create(String publisher, AnnouncementDTO.Create payload);

    /** 修改公告，保留原发布时间与发布人。 */
    Announcement update(AnnouncementDTO.Update payload);

    /** 删除公告，不存在时抛 NotFoundException。 */
    void delete(Long id);
}
