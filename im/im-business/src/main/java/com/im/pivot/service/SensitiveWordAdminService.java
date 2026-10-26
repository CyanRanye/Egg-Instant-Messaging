package com.im.pivot.service;

import com.im.common.result.PageResult;
import com.im.common.result.R;
import com.im.pivot.entity.SensitiveWord;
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
public class SensitiveWordAdminService {
    /** 与数据库列长度保持一致 */
    private static final int MAX_WORD_LENGTH = 64;

    private final SensitiveWordRepository repository;
    private final SensitiveWordService sensitiveWordService;
    private final SensitiveWordRefreshPublisher publisher;

    /**
     * 分页查询词表（包含停用词条）
     */
    public PageResult<SensitiveWord> page(int page, int size) {
        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<SensitiveWord> result = repository.findAll(
                PageRequest.of(safePage, safeSize, Sort.by(Sort.Direction.DESC, "id")));
        return new PageResult<>(result.getContent(), result.getTotalElements(),
                result.getNumber(), result.getSize(), result.getTotalPages());
    }

    /**
     * 新增敏感词
     */
    public R<SensitiveWord> add(SensitiveWord body) {
        String word = normalize(body == null ? null : body.getWord());
        if (word == null) {
            return R.badRequest("敏感词不能为空");
        }
        if (word.length() > MAX_WORD_LENGTH) {
            return R.badRequest("敏感词长度不能超过 " + MAX_WORD_LENGTH + " 个字符");
        }
        if (repository.existsByWord(word)) {
            return R.conflict("该敏感词已存在");
        }

        SensitiveWord entity = new SensitiveWord();
        entity.setWord(word);
        entity.setRemark(body.getRemark());
        entity.setEnabled(body.getEnabled() == null ? Boolean.TRUE : body.getEnabled());
        SensitiveWord saved = repository.save(entity);
        refreshAndBroadcast();
        return R.created("敏感词已添加", saved);
    }

    /**
     * 启用 / 停用敏感词
     */
    public R<SensitiveWord> setEnabled(Long id, boolean enabled) {
        Optional<SensitiveWord> optional = repository.findById(id);
        if (optional.isEmpty()) {
            return R.notFound("敏感词不存在");
        }
        SensitiveWord entity = optional.get();
        if (!enabled && Boolean.TRUE.equals(entity.getEnabled()) && repository.countByEnabledTrue() <= 1) {
            return R.badRequest("至少需要保留一个启用中的敏感词");
        }
        entity.setEnabled(enabled);
        entity.setUpdatedAt(LocalDateTime.now());
        SensitiveWord saved = repository.save(entity);
        refreshAndBroadcast();
        return R.ok(enabled ? "敏感词已启用" : "敏感词已停用", saved);
    }

    /**
     * 删除敏感词
     */
    public R<Void> delete(Long id) {
        if (!repository.existsById(id)) {
            return R.notFound("敏感词不存在");
        }
        repository.deleteById(id);
        refreshAndBroadcast();
        return R.ok("敏感词已删除", null);
    }

    /**
     * 本地立即生效 + 广播其它节点
     */
    private void refreshAndBroadcast() {
        sensitiveWordService.reload();
        publisher.publish(System.currentTimeMillis());
    }

    private static String normalize(String word) {
        if (word == null) {
            return null;
        }
        String trimmed = word.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
