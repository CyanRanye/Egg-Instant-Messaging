package com.im.pivot.repository;

import com.im.pivot.entity.AdminAccountMenu;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface AdminAccountMenuRepository extends JpaRepository<AdminAccountMenu, Long> {

    List<AdminAccountMenu> findByAdminUserId(Long adminUserId);

    /**
     * 批量删除某管理员的授权。
     *
     * <p>用 JPQL 批量删除而不是派生 delete：派生方法走实体删除，Hibernate 在 flush 时
     * 先执行 INSERT 再执行 DELETE，同一事务内"清空后重存"会撞唯一键。
     * 批量删除直接下发 SQL，执行顺序由调用点决定。</p>
     */
    @Modifying
    @Query("DELETE FROM AdminAccountMenu m WHERE m.adminUserId = :adminUserId")
    void deleteByAdminUserId(@Param("adminUserId") Long adminUserId);

    long countByMenuId(Long menuId);
}
