package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.AiRole;

/**
 * AI 角色管理服务（管理端）。
 *
 * <p>校验集中在这里而不是 Controller：提示词、模型名这类字段一旦写错，
 * 表现为「用户点了小助手，弹窗里只有一句不可用」，排查成本很高，
 * 不如在保存时就挡住。</p>
 */
public interface AiRoleService {
    /** 分页（含停用角色，仅超级管理员） */
    PageResult<AiRole> page(String operator, int page, int size);

    /** 新增 */
    AiRole create(String operator, AiRole body);

    /** 编辑（roleCode 允许变更，唯一性会重新校验） */
    AiRole update(String operator, Long id, AiRole body);

    /** 启用 / 停用；停用后用户侧立即不可用（缓存同步失效） */
    AiRole setStatus(String operator, Long id, int status);

    /** 删除；内置私聊小助手不允许删，避免前端调用点直接失效 */
    void delete(String operator, Long id);
}
