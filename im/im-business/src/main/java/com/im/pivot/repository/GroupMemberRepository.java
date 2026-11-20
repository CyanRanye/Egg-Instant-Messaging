package com.im.pivot.repository;

import com.im.pivot.entity.GroupMember;
import com.im.pivot.entity.GroupMemberId;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 群成员关联表仓库（{@code ql_members}）。
 *
 * <p>成员鉴权、我的群分页都走这里的索引查询，不再对 {@code ql.members} 做
 * {@code LIKE '%user%'} 全表扫描。</p>
 */
public interface GroupMemberRepository extends JpaRepository<GroupMember, GroupMemberId> {

    /** 我加入的群：分页（按 ql_members 索引查群） */
    Page<GroupMember> findByUsername(String username, Pageable pageable);

    /** 我加入的群数 */
    long countByUsername(String username);

    /** 成员鉴权：单行主键点查 */
    boolean existsByGroupIdAndUsername(Long groupId, String username);

    /** 群的成员列表：按入群时间升序（同时间再按账户号，保证顺序稳定） */
    List<GroupMember> findByGroupIdOrderByJoinedAtAscUsernameAsc(Long groupId);

    /** 群的成员列表 */
    List<GroupMember> findByGroupId(Long groupId);

    /** 两人是否同群：统计双方都在的群数量（密聊发起校验用） */
    @org.springframework.data.jpa.repository.Query(
            "select count(m) from GroupMember m where m.username = :u1 " +
            "and exists (select 1 from GroupMember o where o.groupId = m.groupId and o.username = :u2)")
    long countSharedGroups(@org.springframework.data.repository.query.Param("u1") String u1,
                           @org.springframework.data.repository.query.Param("u2") String u2);

    /** 踢人 / 退群：返回实际删除行数，人数以此为准 */
    long deleteByGroupIdAndUsername(Long groupId, String username);

    /** 解散群：删除该群全部成员行 */
    long deleteByGroupId(Long groupId);
}
