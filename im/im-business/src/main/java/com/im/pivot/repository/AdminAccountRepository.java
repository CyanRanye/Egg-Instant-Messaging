package com.im.pivot.repository;

import com.im.pivot.entity.AdminAccount;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AdminAccountRepository extends JpaRepository<AdminAccount, Long> {

    Optional<AdminAccount> findByUserId(Long userId);

    List<AdminAccount> findAllByOrderByIdAsc();

    List<AdminAccount> findByUserIdIn(List<Long> userIds);

    long countByIsSuperAndStatus(Boolean isSuper, Integer status);
}
