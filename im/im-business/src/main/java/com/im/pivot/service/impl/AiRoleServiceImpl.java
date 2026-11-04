package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.entity.AiRole;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.AiRoleRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * AI 角色管理服务（管理端）。
 *
 * <p>校验集中在这里而不是 Controller：提示词、模型名这类字段一旦写错，
 * 表现为「用户点了小助手，弹窗里只有一句不可用」，排查成本很高，
 * 不如在保存时就挡住。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiRoleServiceImpl implements AiRoleService {

    private static final Pattern ROLE_CODE_PATTERN = Pattern.compile("^[a-z][a-z0-9_]{2,63}$");
    private static final int MAX_PROMPT_LENGTH = 8000;
    private static final int MAX_TOKENS_LOWER = 100;
    private static final int MAX_TOKENS_UPPER = 4000;
    private static final double DEFAULT_TEMPERATURE = 0.4;

    private final AiRoleRepository repository;
    private final AiRoleRegistry registry;
    private final ArkStreamClient arkStreamClient;
    private final AdminUserService adminUserService;

    /** 分页（含停用角色，仅超级管理员）。 */
    @Override
    public PageResult<AiRole> page(String operator, int page, int size) {
        requireSuperAdmin(operator);
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<AiRole> result = repository.findAll(
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "id")));
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    /** 新增。 */
    @Override
    public AiRole create(String operator, AiRole body) {
        requireSuperAdmin(operator);
        if (body == null) {
            throw new BusinessException("参数不能为空");
        }
        String error = validate(body, null);
        if (error != null) {
            throw new BusinessException(error);
        }

        AiRole entity = new AiRole();
        apply(entity, body);
        entity.setCreatedAt(LocalDateTime.now());
        entity.setUpdatedAt(LocalDateTime.now());
        AiRole saved = repository.save(entity);
        registry.invalidate(saved.getRoleCode());
        log.info("[AI角色] 新增 id={}, code={}", saved.getId(), saved.getRoleCode());
        return saved;
    }

    /** 编辑（roleCode 允许变更，唯一性会重新校验）。 */
    @Override
    public AiRole update(String operator, Long id, AiRole body) {
        requireSuperAdmin(operator);
        if (body == null) {
            throw new BusinessException("参数不能为空");
        }
        Optional<AiRole> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("角色不存在");
        }
        String error = validate(body, id);
        if (error != null) {
            throw new BusinessException(error);
        }

        AiRole entity = existing.get();
        String oldCode = entity.getRoleCode();
        apply(entity, body);
        entity.setUpdatedAt(LocalDateTime.now());
        AiRole saved = repository.save(entity);

        registry.invalidate(oldCode);
        registry.invalidate(saved.getRoleCode());
        log.info("[AI角色] 更新 id={}, code={}", saved.getId(), saved.getRoleCode());
        return saved;
    }

    /** 启用 / 停用；停用后用户侧立即不可用（缓存同步失效）。 */
    @Override
    public AiRole setStatus(String operator, Long id, int status) {
        requireSuperAdmin(operator);
        if (status != AiRole.STATUS_ENABLED && status != AiRole.STATUS_DISABLED) {
            throw new BusinessException("状态值只能是 0 或 1");
        }
        Optional<AiRole> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("角色不存在");
        }
        AiRole entity = existing.get();
        entity.setStatus(status);
        entity.setUpdatedAt(LocalDateTime.now());
        AiRole saved = repository.save(entity);
        registry.invalidate(saved.getRoleCode());
        return saved;
    }

    /** 删除；内置私聊小助手不允许删，避免前端调用点直接失效。 */
    @Override
    public void delete(String operator, Long id) {
        requireSuperAdmin(operator);
        Optional<AiRole> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("角色不存在");
        }
        AiRole entity = existing.get();
        if ("private_reply_helper".equals(entity.getRoleCode())) {
            throw new BusinessException("内置的对话小助手不可删除，如需下线请改为停用");
        }
        repository.delete(entity);
        registry.invalidate(entity.getRoleCode());
        log.info("[AI角色] 删除 id={}, code={}", id, entity.getRoleCode());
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
     * 校验并返回第一条错误；通过返回 null。
     *
     * @param selfId 编辑时传当前 id，用于排除自身的唯一性冲突
     */
    private String validate(AiRole body, Long selfId) {
        String code = trim(body.getRoleCode());
        if (code == null || !ROLE_CODE_PATTERN.matcher(code).matches()) {
            return "角色标识需以小写字母开头，仅含小写字母、数字、下划线，长度 3~64";
        }
        if (trim(body.getRoleName()) == null) {
            return "角色名称不能为空";
        }
        if (trim(body.getRoleName()).length() > 64) {
            return "角色名称不能超过 64 个字符";
        }
        Integer type = body.getRoleType();
        if (type == null || (type != AiRole.TYPE_PRIVATE && type != AiRole.TYPE_GROUP)) {
            return "角色类型只能是 1（对话小助手）或 2（群聊助手）";
        }
        if (arkStreamClient.resolve(body.getModelName()) == null) {
            return "模型不存在，可选：" + String.join("、", arkStreamClient.modelKeys());
        }
        String prompt = trim(body.getSystemPrompt());
        if (prompt == null) {
            return "角色提示词不能为空";
        }
        if (prompt.length() > MAX_PROMPT_LENGTH) {
            return "角色提示词不能超过 " + MAX_PROMPT_LENGTH + " 个字符";
        }
        Double temperature = body.getTemperature();
        if (temperature != null && (temperature < 0 || temperature > 1)) {
            return "温度需在 0~1 之间，建议 0.3~0.5";
        }
        Integer maxTokens = body.getMaxTokens();
        if (maxTokens != null && (maxTokens < MAX_TOKENS_LOWER || maxTokens > MAX_TOKENS_UPPER)) {
            return "输出上限需在 " + MAX_TOKENS_LOWER + "~" + MAX_TOKENS_UPPER + " 之间";
        }

        Optional<AiRole> sameCode = repository.findByRoleCode(code);
        if (sameCode.isPresent() && !sameCode.get().getId().equals(selfId)) {
            return "该角色标识已被占用";
        }
        return null;
    }

    /** 把请求体字段搬到实体上，顺带做归一化与默认值兜底 */
    private void apply(AiRole target, AiRole body) {
        target.setRoleCode(trim(body.getRoleCode()));
        target.setRoleName(trim(body.getRoleName()));
        target.setRoleType(body.getRoleType());
        /**
         * 模型名统一存归一化写法，与 ArkStreamClient 的 key 保持一致
         */
        String modelName = AiModelRegistry.normalizeModelKey(body.getModelName());
        target.setModelName(modelName);
        target.setSystemPrompt(body.getSystemPrompt().trim());
        target.setTemperature(body.getTemperature() == null ? DEFAULT_TEMPERATURE : body.getTemperature());
        target.setMaxTokens(body.getMaxTokens() == null ? 800 : body.getMaxTokens());
        target.setStatus(body.getStatus() == null ? AiRole.STATUS_ENABLED : body.getStatus());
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
}
