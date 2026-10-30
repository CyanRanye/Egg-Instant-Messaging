package com.im.pivot.repository;

import com.im.pivot.entity.AiRole;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * AI 角色仓库
 */
public interface AiRoleRepository extends JpaRepository<AiRole, Long> {

    Optional<AiRole> findByRoleCode(String roleCode);

    boolean existsByRoleCode(String roleCode);

    List<AiRole> findAllByStatusOrderByIdAsc(Integer status);

    /** 是否有角色引用了该模型：删除模型前必须挡住，否则助手会直接不可用 */
    boolean existsByModelName(String modelName);

    long countByModelName(String modelName);
}
