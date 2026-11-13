package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.entity.AiRole;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.AiRoleRepository;
import com.im.pivot.repository.GroupAiBotRepository;
import com.im.pivot.entity.GroupAiBot;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    /** 群机器人门槛下限：1 人群没有接话场景，至少要能凑出对话 */
    private static final int MIN_GROUP_MEMBERS_LOWER = 2;
    /** 与 GroupServiceImpl.MAX_GROUP_MEMBERS 对齐，门槛高于群容量等于永远开不了 */
    private static final int MIN_GROUP_MEMBERS_UPPER = 50;
    /** 冷却上限，避免管理员填出一个事实上不可用的值 */
    private static final int COOLDOWN_UPPER = 3600;

    private final AiRoleRepository repository;
    private final AiRoleRegistry registry;
    private final ArkStreamClient arkStreamClient;
    /** 角色停用时要把全量群绑定一起下线，否则「管理员已停用」会被群主的旧开关绕过 */
    private final GroupAiBotRepository groupAiBotRepository;

    /** 分页（含停用角色，仅超级管理员）。 */
    @Override
    public PageResult<AiRole> page(String operator, int page, int size) {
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

    /** 编辑（内置角色仅允许改内容类配置）。 */
    @Transactional
    @Override
    public AiRole update(String operator, Long id, AiRole body) {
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
        /**
         * 内置角色的标识与用途是外部契约：群绑定表按 roleCode 关联、前端调用点按
         * roleCode 定位，改掉任意一个都会让已有链路静默失效，因此只允许改内容类配置
         */
        if (AiRole.isBuiltin(oldCode)) {
            if (!oldCode.equals(trim(body.getRoleCode()))) {
                throw new BusinessException("内置角色的标识不可修改");
            }
            if (!Integer.valueOf(entity.getRoleType()).equals(body.getRoleType())) {
                throw new BusinessException("内置角色的类型不可修改");
            }
        }
        Integer oldStatus = entity.getStatus();
        apply(entity, body);
        entity.setUpdatedAt(LocalDateTime.now());
        AiRole saved = repository.save(entity);

        /**
         * 编辑表单里也能把状态从启用改成停用，所以状态同步不能只挂在 setStatus 上，
         * 否则会出现「列表显示已停用、群里小悠还在说话」
         */
        syncBindingsOnDisable(saved, oldStatus);

        registry.invalidate(oldCode);
        registry.invalidate(saved.getRoleCode());
        log.info("[AI角色] 更新 id={}, code={}", saved.getId(), saved.getRoleCode());
        return saved;
    }

    /** 启用 / 停用；停用后用户侧立即不可用，并把全量群绑定一起下线。 */
    @Transactional
    @Override
    public AiRole setStatus(String operator, Long id, int status) {
        if (status != AiRole.STATUS_ENABLED && status != AiRole.STATUS_DISABLED) {
            throw new BusinessException("状态值只能是 0 或 1");
        }
        Optional<AiRole> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("角色不存在");
        }
        AiRole entity = existing.get();
        Integer oldStatus = entity.getStatus();
        entity.setStatus(status);
        entity.setUpdatedAt(LocalDateTime.now());
        AiRole saved = repository.save(entity);
        syncBindingsOnDisable(saved, oldStatus);
        registry.invalidate(saved.getRoleCode());
        return saved;
    }

    /**
     * 角色从「启用」变为「停用」时，把全量群绑定一起下线。
     *
     * <p>置 0 而不是删行：绑定关系本身是群主的意愿，管理员停用只是临时措施。
     * 保留行之后，管理员重新启用角色时群里能看到「已关闭」状态并由群主决定要不要再开；
     * 若直接删行，管理员一次误操作就会把全平台的开启记录清空。</p>
     */
    private void syncBindingsOnDisable(AiRole saved, Integer oldStatus) {
        if (saved == null
                || !Integer.valueOf(AiRole.STATUS_DISABLED).equals(saved.getStatus())
                || Integer.valueOf(AiRole.STATUS_DISABLED).equals(oldStatus)) {
            return;
        }
        int affected = groupAiBotRepository.disableAllByRoleCode(
                saved.getRoleCode(), GroupAiBot.DISABLED);
        if (affected > 0) {
            log.info("[AI角色] 角色停用，已下线 {} 个群的机器人绑定: role={}",
                    affected, saved.getRoleCode());
        }
    }

    /** 删除；内置角色不允许删，避免前端调用点或群绑定直接失效。 */
    @Override
    public void delete(String operator, Long id) {
        Optional<AiRole> existing = repository.findById(id);
        if (existing.isEmpty()) {
            throw new NotFoundException("角色不存在");
        }
        AiRole entity = existing.get();
        if (AiRole.isBuiltin(entity.getRoleCode())) {
            throw new BusinessException("内置角色不可删除，如需下线请改为停用");
        }
        repository.delete(entity);
        registry.invalidate(entity.getRoleCode());
        log.info("[AI角色] 删除 id={}, code={}", id, entity.getRoleCode());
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
        if (type == null || (type != AiRole.TYPE_PRIVATE
                && type != AiRole.TYPE_GROUP
                && type != AiRole.TYPE_GROUP_BOT)) {
            return "角色类型只能是 1（对话小助手）、2（群聊助手）或 3（群聊机器人）";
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
        Integer minGroupMembers = body.getMinGroupMembers();
        if (minGroupMembers != null
                && (minGroupMembers < MIN_GROUP_MEMBERS_LOWER || minGroupMembers > MIN_GROUP_MEMBERS_UPPER)) {
            return "群机器人最少人数需在 " + MIN_GROUP_MEMBERS_LOWER + "~" + MIN_GROUP_MEMBERS_UPPER + " 之间";
        }
        Integer cooldown = body.getSummonCooldownSeconds();
        if (cooldown != null && (cooldown < 0 || cooldown > COOLDOWN_UPPER)) {
            return "召唤冷却需在 0~" + COOLDOWN_UPPER + " 秒之间";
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
        /**
         * 群机器人的两个参数只对内置小悠有意义，其它角色保持默认值即可，
         * 避免运营在无关角色上看到一个永远不生效的输入框
         */
        target.setMinGroupMembers(body.getMinGroupMembers() == null
                ? 3 : body.getMinGroupMembers());
        target.setSummonCooldownSeconds(body.getSummonCooldownSeconds() == null
                ? 30 : body.getSummonCooldownSeconds());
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
