package com.im.pivot.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.im.pivot.entity.AiModel;
import com.im.pivot.repository.AiModelRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * AI 模型注册表。
 *
 * <p>模型条数是「个位数到几十」的静态配置，而每次对话请求都要查一次
 * 「这个 key 对应哪个 endpoint」，所以整表缓存在进程里，控制台保存后主动失效，
 * 多节点靠 TTL 收敛（默认 60 秒）。</p>
 *
 * <p>缓存的是<b>整表启用列表</b>而不是单条：列表本身很小，一次加载后
 * resolve / 下拉列表 / 角色校验全部命中同一个缓存，避免三种加载器各查一次库。</p>
 */
@Slf4j
@Service
public class AiModelRegistry {

    /** 整表缓存的固定 key */
    private static final String ALL_ENABLED = "ALL";

    private final AiModelRepository repository;
    private final Cache<String, List<AiModel>> cache;

    /**
     * 构造模型注册表
     */
    public AiModelRegistry(AiModelRepository repository,
                           @Value("${ai.model.cache.ttl-seconds:60}") long ttlSeconds) {
        this.repository = repository;
        this.cache = Caffeine.newBuilder()
                .maximumSize(1)
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, ttlSeconds)))
                .build();
    }

    /**
     * 模型标识归一化：小写，空格与下划线统一成连字符。
     *
     * <p>历史写法里存在 {@code "GLM 5.3-flash"}（带空格），归一到
     * {@code "glm-5.3-flash"} 后才能和库里的 key 对上。
     * 放在这里而不是调用方，是为了保证「前端传参 / 数据库存值 / 角色引用」
     * 三处用的是同一套规则。</p>
     */
    public static String normalizeModelKey(String raw) {
        if (raw == null) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace(' ', '-').replace('_', '-');
    }

    /** 全部启用模型，按 sortOrder、id 升序 */
    public List<AiModel> enabledModels() {
        List<AiModel> cached = cache.getIfPresent(ALL_ENABLED);
        if (cached != null) {
            return cached;
        }
        List<AiModel> loaded = load();
        /**
         * 空列表不入缓存：建表脚本刚执行完 / 管理员刚加完模型时，
         * 如果缓存了空结果，接下来 60 秒一直「没有可用模型」，会被当成新 bug。
         */
        if (!loaded.isEmpty()) {
            cache.put(ALL_ENABLED, loaded);
        }
        return loaded;
    }

    /**
     * 按标识取启用模型；不存在或已停用返回 empty。
     * 先精确匹配再归一化匹配，兼容库里存了带空格 key 的历史数据。
     */
    public Optional<AiModel> findEnabled(String modelKey) {
        if (modelKey == null || modelKey.isBlank()) {
            return Optional.empty();
        }
        List<AiModel> models = enabledModels();
        String normalized = normalizeModelKey(modelKey);
        for (AiModel model : models) {
            if (normalized != null && normalized.equals(model.getModelKey())) {
                return Optional.of(model);
            }
        }
        return Optional.empty();
    }

    /** 启用模型的标识列表，顺序与 {@link #enabledModels()} 一致 */
    public List<String> enabledKeys() {
        List<String> keys = new ArrayList<>();
        for (AiModel model : enabledModels()) {
            keys.add(model.getModelKey());
        }
        return keys;
    }

    /** 控制台保存/删除后调用；多节点之间靠 TTL 收敛 */
    public void invalidate() {
        cache.invalidateAll();
    }

    /**
     * 从数据库加载启用的模型清单并构建本地注册表
     */
    private List<AiModel> load() {
        try {
            List<AiModel> list = repository
                    .findAllByStatusOrderBySortOrderAscIdAsc(AiModel.STATUS_ENABLED);
            return List.copyOf(list);
        } catch (Exception e) {
            /**
             * 回源失败不要把异常抛给每次对话请求：降级为空列表，调用方会走「模型不可用」
             */
            log.error("[AI模型] 加载模型表失败，本次返回空列表", e);
            return List.of();
        }
    }
}
