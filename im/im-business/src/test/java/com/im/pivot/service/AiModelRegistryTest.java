package com.im.pivot.service;

import com.im.pivot.entity.AiModel;
import com.im.pivot.repository.AiModelRepository;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 模型注册表测试：标识归一化、缓存命中、停用模型不可解析。
 *
 * <p>这几条是「换模型不发版」的正确性前提——归一化写错会让管理员存进去的 key
 * 永远解析不到接入点，而报错信息只会是「无效的模型选择」。</p>
 */
class AiModelRegistryTest {

    private AiModel model(String key, String endpoint, int status, int sortOrder) {
        AiModel m = new AiModel();
        m.setModelKey(key);
        m.setDisplayName(key.toUpperCase());
        m.setEndpointId(endpoint);
        m.setStatus(status);
        m.setSortOrder(sortOrder);
        return m;
    }

    @Test
    void normalizesCaseSpacesAndUnderscores() {
        assertEquals("glm-5.3-flash", AiModelRegistry.normalizeModelKey("GLM 5.3-flash"));
        assertEquals("kimi-3.1-pro", AiModelRegistry.normalizeModelKey("  Kimi-3.1-Pro  "));
        assertEquals("deepseek-4.1-flash", AiModelRegistry.normalizeModelKey("deepseek_4.1_flash"));
        assertNull(AiModelRegistry.normalizeModelKey(null));
    }

    @Test
    void resolvesLegacySpacedKeyToStoredKey() {
        AiModelRepository repo = mock(AiModelRepository.class);
        when(repo.findAllByStatusOrderBySortOrderAscIdAsc(anyInt()))
                .thenReturn(List.of(model("glm-5.3-flash", "ep-glm", 1, 30)));

        AiModelRegistry registry = new AiModelRegistry(repo, 60);

        // 历史前端写法带空格，也要能解析到
        assertTrue(registry.findEnabled("GLM 5.3-flash").isPresent());
        assertEquals("ep-glm", registry.findEnabled("glm-5.3-flash").orElseThrow().getEndpointId());
        assertFalse(registry.findEnabled("not-exist").isPresent());
        assertFalse(registry.findEnabled("").isPresent());
    }

    @Test
    void loadsOnceThenServesFromCache() {
        AiModelRepository repo = mock(AiModelRepository.class);
        when(repo.findAllByStatusOrderBySortOrderAscIdAsc(anyInt()))
                .thenReturn(List.of(
                        model("a-model", "ep-a", 1, 10),
                        model("b-model", "ep-b", 1, 20)));

        AiModelRegistry registry = new AiModelRegistry(repo, 60);

        assertEquals(List.of("a-model", "b-model"), registry.enabledKeys());
        registry.findEnabled("a-model");
        registry.findEnabled("b-model");
        // 三次调用只查一次库：对话热路径不能每条消息查一次模型表
        verify(repo, times(1)).findAllByStatusOrderBySortOrderAscIdAsc(anyInt());
    }

    @Test
    void invalidateReloadsAfterAdminEdit() {
        AiModelRepository repo = mock(AiModelRepository.class);
        when(repo.findAllByStatusOrderBySortOrderAscIdAsc(anyInt()))
                .thenReturn(List.of(model("a-model", "ep-a", 1, 10)))
                .thenReturn(List.of(model("a-model", "ep-a", 1, 10), model("c-model", "ep-c", 1, 30)));

        AiModelRegistry registry = new AiModelRegistry(repo, 60);
        assertEquals(1, registry.enabledKeys().size());

        registry.invalidate();
        assertEquals(2, registry.enabledKeys().size());
    }

    @Test
    void repositoryFailureDegradesToEmptyInsteadOfThrowing() {
        AiModelRepository repo = mock(AiModelRepository.class);
        when(repo.findAllByStatusOrderBySortOrderAscIdAsc(anyInt()))
                .thenThrow(new IllegalStateException("table not found"));

        AiModelRegistry registry = new AiModelRegistry(repo, 60);

        // 表没建时不能让每次对话都 500，降级成「没有可用模型」由上层给提示
        assertTrue(registry.enabledKeys().isEmpty());
    }
}
