package com.im.pivot.repository;

import com.im.pivot.entity.IpBlacklist;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

/**
 * IP 黑名单仓库接口
 */
public interface IpBlacklistRepository extends JpaRepository<IpBlacklist, Long> {
    Optional<IpBlacklist> findByIp(String ip);
    boolean existsByIp(String ip);
    void deleteByIp(String ip);

    // 供启动时分批加载使用
    Page<IpBlacklist> findAll(Pageable pageable);
}