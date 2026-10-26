package com.im.pivot.repository;

import com.im.pivot.entity.SensitiveWord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 敏感词仓库接口
 */
public interface SensitiveWordRepository extends JpaRepository<SensitiveWord, Long> {
    boolean existsByWord(String word);

    /** 热路径词表来源：只取启用中的词条 */
    List<SensitiveWord> findAllByEnabledTrue();

    long countByEnabledTrue();
}
