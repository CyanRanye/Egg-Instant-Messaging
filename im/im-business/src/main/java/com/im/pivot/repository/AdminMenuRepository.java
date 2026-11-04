package com.im.pivot.repository;

import com.im.pivot.entity.AdminMenu;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdminMenuRepository extends JpaRepository<AdminMenu, Long> {

    List<AdminMenu> findAllByOrderBySortAscIdAsc();

    Optional<AdminMenu> findByMenuCode(String menuCode);

    Optional<AdminMenu> findByPermCode(String permCode);

    boolean existsByMenuCode(String menuCode);

    boolean existsByPermCode(String permCode);

    List<AdminMenu> findByIdIn(List<Long> ids);
}
