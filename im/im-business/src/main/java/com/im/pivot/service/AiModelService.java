package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.pivot.entity.AiModel;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.AiModelRepository;
import com.im.pivot.repository.AiRoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * AI 模型管理服务（管理端）。
 *
 * <p>写操作成功后必须让 {@link AiModelRegistry} 失效：注册表是进程内缓存，
 * 不失效的话控制台刚加的模型要等 TTL（默认 60 秒）才出现在前端下拉里，
 * 管理员会以为自己没保存成功。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiModelService {

    /** 模型标识：小写字母开头，允许小写字母/数字/连字符/点*/
    private static final Pattern MODEL_KEY_PATTERN = Pattern.compile("^[a-z][a-z0-9.\\-]{1,63}$");
    private static final int MAX_ENDPOINT_LENGTH = 128;
    private static final int DEFAULT_SORT_ORDER = 100;

    private final AiModelRepository repository;
    private final AiRoleRepository aiRoleRepository;
    private final AiModelRegistry registry;
    private final AdminUserService adminUserService;

    /**
     * 全部模型（含停用），供下拉框使用。
     *
     * <p>返回停用项而不是只返回启用项：角色配置页需要显示「当前角色引用的模型已被停用」，
     * 否则下拉框会静默变成空选中，管理员不知道发生了什么。
     * 对话页自行过滤掉 {@code status != 1} 的项。</p>
     */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> data = new ArrayList<>();
        for (AiModel model : repository.findAll(
                Sort.by(Sort.Direction.ASC, "sortOrder").and(Sort.by(Sort.Direction.ASC, "id")))) {
            Map<String, Object> item = new LinkedHashMap<>(3);
            item.put("key", model.getModelKey());
            item.put("label", model.getDisplayName());
            item.put("status", model.getStatus());
            data.add(item);
        }
        return data;
    }

    /** 分页（含停用模型，仅超级管理员） */
    public PageResult<AiModel> page(String operator, int page, int size) {
        requireSuperAdmin(operator);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<AiModel> result = repository.findAll(
                PageRequest.of(safePage, safeSize,
                        Sort.by(Sort.Direction.ASC, "sortOrder").and(Sort.by(Sort.Direction.ASC, "id"))));
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    /**
     * 新增模型
     */
    public AiModel create(String operator, AiModel body) {
        requireSuperAdmin(operator);
        if (body == null) {
            throw new BusinessException("参数不能为空");
        }
        String error = validate(body, null);
        if (error != null) {
            throw new BusinessException(error);
        }
        AiModel entity = new AiModel();
        apply(entity, body);
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        AiModel saved = repository.save(entity);
        registry.invalidate();
        log.info("[AI模型] 新增 id={}, key={}, endpoint={}",
                saved.getId(), saved.getModelKey(), maskEndpoint(saved.getEndpointId()));
        return saved;
    }

    /**
     * 编辑模型
     */
    public ModelSaveResult update(String operator, Long id, AiModel body) {
        requireSuperAdmin(operator);
        if (body == null) {
            throw new BusinessException("参数不能为空");
        }
        Optional<AiModel> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("模型不存在");
        }
        String error = validate(body, id);
        if (error != null) {
            throw new BusinessException(error);
        }

        AiModel entity = existing.get();
        String oldKey = entity.getModelKey();
        apply(entity, body);
        entity.setUpdatedAt(LocalDateTime.now());
        AiModel saved = repository.save(entity);
        registry.invalidate();

        /**
         * 改了标识要提醒：所有引用旧标识的角色都会解析不到模型
         */
        if (!oldKey.equals(saved.getModelKey())) {
            long refs = aiRoleRepository.countByModelName(oldKey);
            if (refs > 0) {
                log.warn("[AI模型] 标识已由 {} 改为 {}，仍有 {} 个角色引用旧标识，需要一并修改",
                        oldKey, saved.getModelKey(), refs);
                return new ModelSaveResult(saved,
                        "保存成功，但有 " + refs + " 个角色仍引用旧标识 " + oldKey + "，请到「AI 角色管理」同步修改");
            }
        }
        log.info("[AI模型] 更新 id={}, key={}", saved.getId(), saved.getModelKey());
        return new ModelSaveResult(saved, "保存成功");
    }

    /**
     * 启用或停用模型
     */
    public ModelSaveResult setStatus(String operator, Long id, int status) {
        requireSuperAdmin(operator);
        if (status != AiModel.STATUS_ENABLED && status != AiModel.STATUS_DISABLED) {
            throw new BusinessException("状态值只能是 0 或 1");
        }
        Optional<AiModel> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("模型不存在");
        }
        AiModel entity = existing.get();
        entity.setStatus(status);
        entity.setUpdatedAt(LocalDateTime.now());
        AiModel saved = repository.save(entity);
        registry.invalidate();

        if (status == AiModel.STATUS_DISABLED) {
            long refs = aiRoleRepository.countByModelName(saved.getModelKey());
            if (refs > 0) {
                return new ModelSaveResult(saved,
                        "已停用，但有 " + refs + " 个角色仍引用该模型，它们的助手会返回「模型暂不可用」");
            }
        }
        return new ModelSaveResult(saved, status == AiModel.STATUS_ENABLED ? "已启用" : "已停用");
    }

    /**
     * 删除模型。
     */
    public void delete(String operator, Long id) {
        requireSuperAdmin(operator);
        Optional<AiModel> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("模型不存在");
        }
        AiModel entity = existing.get();
        long refs = aiRoleRepository.countByModelName(entity.getModelKey());
        if (refs > 0) {
            throw new BusinessException("该模型正被 " + refs + " 个角色引用，请先在「AI 角色管理」里改掉这些角色，或改为停用");
        }
        repository.delete(entity);
        registry.invalidate();
        log.info("[AI模型] 删除 id={}, key={}", id, entity.getModelKey());
    }

    /**
     * 校验操作者必须具备超级管理员权限，否则抛出 403
     */
    private void requireSuperAdmin(String operator) {
        if (!adminUserService.isSuperAdmin(operator)) {
            throw new ForbiddenException("无权限访问");
        }
    }

    /**
     * 模型保存结果：实体 + 需要提示给管理员的文案
     */
    public record ModelSaveResult(AiModel model, String message) {
    }

    /**
     * 校验模型参数，返回第一条错误信息
     */
    private String validate(AiModel body, Long selfId) {
        String key = trim(body.getModelKey());
        if (key == null || !MODEL_KEY_PATTERN.matcher(key).matches()) {
            return "模型标识需以小写字母开头，仅含小写字母、数字、连字符、点，长度 2~64";
        }
        String displayName = trim(body.getDisplayName());
        if (displayName == null) {
            return "展示名不能为空";
        }
        if (displayName.length() > 64) {
            return "展示名不能超过 64 个字符";
        }
        String endpointId = trim(body.getEndpointId());
        if (endpointId == null) {
            return "接入点 ID 不能为空";
        }
        if (endpointId.length() > MAX_ENDPOINT_LENGTH) {
            return "接入点 ID 不能超过 " + MAX_ENDPOINT_LENGTH + " 个字符";
        }
        if (body.getSortOrder() != null && (body.getSortOrder() < 0 || body.getSortOrder() > 99999)) {
            return "排序值需在 0~99999 之间";
        }

        Optional<AiModel> sameKey = repository.findByModelKey(key);
        if (sameKey.isPresent() && !sameKey.get().getId().equals(selfId)) {
            return "该模型标识已存在";
        }
        return null;
    }

    /**
     * 把请求体字段复制到实体并做归一化
     */
    private void apply(AiModel target, AiModel body) {
        target.setModelKey(trim(body.getModelKey()));
        target.setDisplayName(trim(body.getDisplayName()));
        target.setEndpointId(trim(body.getEndpointId()));
        target.setSortOrder(body.getSortOrder() == null ? DEFAULT_SORT_ORDER : body.getSortOrder());
        target.setStatus(body.getStatus() == null ? AiModel.STATUS_ENABLED : body.getStatus());
    }

    /**
     * 去除首尾空白，空串返回 null
     */
    private String trim(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 日志里不打完整 endpoint（形如 ep-xxx 的唯一标识，属基础设施细节） */
    private String maskEndpoint(String endpointId) {
        if (endpointId == null || endpointId.length() <= 8) {
            return "***";
        }
        return endpointId.substring(0, 6) + "***";
    }
}
