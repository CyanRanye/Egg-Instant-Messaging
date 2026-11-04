package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.SensitiveWord;

/**
 * 敏感词管理服务（管理端）
 * 写库成功后：本节点立即重建词表 + 通过 Redis 发布订阅通知其它节点重建。
 * 不额外包事务：单条仓库调用本身带事务，返回时已提交，避免广播出尚未落库的词表。
 */
public interface SensitiveWordAdminService {
    /**
     * 管理端分页查询词表（包含停用词条，含超级管理员校验）
     */
    PageResult<SensitiveWord> page(String operator, int page, int size);

    /**
     * 管理端新增敏感词（含超级管理员校验）
     */
    SensitiveWord add(String operator, SensitiveWord body);

    /**
     * 管理端启用 / 停用敏感词（含超级管理员校验）
     */
    SensitiveWord setEnabled(String operator, Long id, boolean enabled);

    /**
     * 管理端删除敏感词（含超级管理员校验）
     */
    void delete(String operator, Long id);

    /**
     * 分页查询词表（包含停用词条）
     */
    PageResult<SensitiveWord> page(int page, int size);

    /**
     * 新增敏感词
     */
    SensitiveWord add(SensitiveWord body);

    /**
     * 启用 / 停用敏感词
     */
    SensitiveWord setEnabled(Long id, boolean enabled);

    /**
     * 删除敏感词
     */
    void delete(Long id);
}
