package com.im.pivot.repository;

import com.im.pivot.entity.AiModel;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * AI 模型仓库
 */
public interface AiModelRepository extends JpaRepository<AiModel, Long> {

    Optional<AiModel> findByModelKey(String modelKey);

    boolean existsByModelKey(String modelKey);

    /** 热路径：按排序取全部启用模型，供注册表整表加载 */
    List<AiModel> findAllByStatusOrderBySortOrderAscIdAsc(Integer status);
}
