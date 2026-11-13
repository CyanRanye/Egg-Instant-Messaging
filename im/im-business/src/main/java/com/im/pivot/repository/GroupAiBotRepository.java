package com.im.pivot.repository;

import com.im.pivot.entity.GroupAiBot;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 群 AI 机器人绑定仓库（{@code ql_ai_bot}）。
 */
public interface GroupAiBotRepository extends JpaRepository<GroupAiBot, Long> {

    /** 单群单角色定位：唯一键点查，添加/开启/移除都走它 */
    Optional<GroupAiBot> findByGroupIdAndRoleCode(Long groupId, String roleCode);

    /** 群列表 / 群详情批量判定是否开启了某个机器人 */
    List<GroupAiBot> findByGroupIdInAndRoleCode(Collection<Long> groupIds, String roleCode);

    /**
     * 管理员停用角色时全量下线。
     *
     * <p>只更新 {@code enabled=1} 的行，重复调用无副作用；
     * 保留行本身（不物理删除），这样管理员重新启用后群里仍能看到「已关闭」的机器人
     * 并自行决定要不要再开。</p>
     *
     * @return 实际被下线的群数
     */
    @Transactional
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("UPDATE GroupAiBot b SET b.enabled = :disabled, b.updatedAt = CURRENT_TIMESTAMP "
            + "WHERE b.roleCode = :roleCode AND b.enabled = 1")
    int disableAllByRoleCode(@Param("roleCode") String roleCode, @Param("disabled") int disabled);

    /** 群解散时清理绑定，避免留下指向已不存在群的行 */
    @Transactional
    long deleteByGroupId(Long groupId);
}
