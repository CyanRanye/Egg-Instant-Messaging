package com.im.pivot.service.impl;

import com.im.pivot.service.*;

import com.im.common.result.PageResult;
import com.im.pivot.entity.SensitiveWord;
import com.im.pivot.handler.GlobalExceptionHandler.BusinessException;
import com.im.pivot.handler.GlobalExceptionHandler.ConflictException;
import com.im.pivot.handler.GlobalExceptionHandler.ForbiddenException;
import com.im.pivot.handler.GlobalExceptionHandler.NotFoundException;
import com.im.pivot.repository.SensitiveWordRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Optional;

/**
 * 敏感词管理服务（管理端）
 * 写库成功后：本节点立即重建词表 + 通过 Redis 发布订阅通知其它节点重建。
 * 不额外包事务：单条仓库调用本身带事务，返回时已提交，避免广播出尚未落库的词表。
 */
@Service
@RequiredArgsConstructor
public class SensitiveWordAdminServiceImpl implements SensitiveWordAdminService {
    /** 与数据库列长度保持一致 */
    private static final int MAX_WORD_LENGTH = 64;

    private final SensitiveWordRepository repository;
    private final SensitiveWordService sensitiveWordService;
    private final SensitiveWordRefreshPublisher publisher;
    private final AdminUserService adminUserService;

    /** 管理端分页查询词表（包含停用词条，含超级管理员校验）。 */
    @Override
    public PageResult<SensitiveWord> page(String operator, int page, int size) {
        requireSuperAdmin(operator);
        return page(page, size);
    }

    /** 管理端新增敏感词（含超级管理员校验）。 */
    @Override
    public SensitiveWord add(String operator, SensitiveWord body) {
        requireSuperAdmin(operator);
        return add(body);
    }

    /** 管理端启用 / 停用敏感词（含超级管理员校验）。 */
    @Override
    public SensitiveWord setEnabled(String operator, Long id, boolean enabled) {
        requireSuperAdmin(operator);
        return setEnabled(id, enabled);
    }

    /** 管理端删除敏感词（含超级管理员校验）。 */
    @Override
    public void delete(String operator, Long id) {
        requireSuperAdmin(operator);
        delete(id);
    }

    /**
     * 校验操作者必须具备超级管理员权限，否则抛出 403
     */
    private void requireSuperAdmin(String operator) {
        if (!adminUserService.isSuperAdmin(operator)) {
            throw new ForbiddenException("无权限访问");
        }
    }

    /** 分页查询词表（包含停用词条）。 */
    @Override
    public PageResult<SensitiveWord> page(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<SensitiveWord> result = repository.findAll(
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "id")));
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    /** 新增敏感词。 */
    @Override
    public SensitiveWord add(SensitiveWord body) {
        String word = normalize(body == null ? null : body.getWord());
        if (word == null) {
            throw new BusinessException("敏感词不能为空");
        }
        if (word.length() > MAX_WORD_LENGTH) {
            throw new BusinessException("敏感词长度不能超过 " + MAX_WORD_LENGTH + " 个字符");
        }
        if (repository.existsByWord(word)) {
            throw new ConflictException("该敏感词已存在");
        }

        SensitiveWord entity = new SensitiveWord();
        entity.setWord(word);
        entity.setRemark(body.getRemark());
        entity.setEnabled(body.getEnabled() == null ? Boolean.TRUE : body.getEnabled());
        SensitiveWord saved = repository.save(entity);
        refreshAndBroadcast();
        return saved;
    }

    /** 启用 / 停用敏感词。 */
    @Override
    public SensitiveWord setEnabled(Long id, boolean enabled) {
        Optional<SensitiveWord> optional = repository.findById(id);
        if (optional.isEmpty()) {
            throw new NotFoundException("敏感词不存在");
        }
        SensitiveWord entity = optional.get();
        if (!enabled && Boolean.TRUE.equals(entity.getEnabled()) && repository.countByEnabledTrue() <= 1) {
            throw new BusinessException("至少需要保留一个启用中的敏感词");
        }
        entity.setEnabled(enabled);
        entity.setUpdatedAt(LocalDateTime.now());
        SensitiveWord saved = repository.save(entity);
        refreshAndBroadcast();
        return saved;
    }

    /** 删除敏感词。 */
    @Override
    public void delete(Long id) {
        if (!repository.existsById(id)) {
            throw new NotFoundException("敏感词不存在");
        }
        repository.deleteById(id);
        refreshAndBroadcast();
    }

    /**
     * 本地立即生效 + 广播其它节点
     */
    private void refreshAndBroadcast() {
        sensitiveWordService.reload();
        publisher.publish(System.currentTimeMillis());
    }

    /**
     * 去除首尾空白，空串返回 null
     */
    private static String normalize(String word) {
        if (word == null) {
            return null;
        }
        String trimmed = word.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
