package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.AiModel;
import java.util.List;
import java.util.Map;

/**
 * AI 模型管理服务（管理端）。
 *
 * <p>写操作成功后必须让 {@link AiModelRegistry} 失效：注册表是进程内缓存，
 * 不失效的话控制台刚加的模型要等 TTL（默认 60 秒）才出现在前端下拉里，
 * 管理员会以为自己没保存成功。</p>
 */
public interface AiModelService {
    /**
     * 模型保存结果：实体 + 需要提示给管理员的文案
     */
    record ModelSaveResult(AiModel model, String message) {
    }

    /**
     * 全部模型（含停用），供下拉框使用。
     *
     * <p>返回停用项而不是只返回启用项：角色配置页需要显示「当前角色引用的模型已被停用」，
     * 否则下拉框会静默变成空选中，管理员不知道发生了什么。
     * 对话页自行过滤掉 {@code status != 1} 的项。</p>
     */
    List<Map<String, Object>> list();

    /** 分页（含停用模型，仅超级管理员） */
    PageResult<AiModel> page(String operator, int page, int size);

    /**
     * 新增模型
     */
    AiModel create(String operator, AiModel body);

    /**
     * 编辑模型
     */
    ModelSaveResult update(String operator, Long id, AiModel body);

    /**
     * 启用或停用模型
     */
    ModelSaveResult setStatus(String operator, Long id, int status);

    /**
     * 删除模型。
     */
    void delete(String operator, Long id);
}
