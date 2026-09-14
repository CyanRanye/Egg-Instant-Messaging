package com.im.pivot.repository;

import com.im.pivot.entity.UserContact;
import jakarta.transaction.Transactional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.List;

/**
 * 用户联系人仓库接口
 */
public interface UserContactRepository extends JpaRepository<UserContact, Long> {

    List<UserContact> findByUsername(String username);

    boolean existsByUsernameAndContactUsername(String username, String contactUsername);

    @Query("SELECT u.contactUsername FROM UserContact u WHERE u.username = ?1")
    List<String> findContactUsernamesByUsername(String username);

    @Transactional
    @Modifying
    void deleteByUsernameAndContactUsername(String username, String contactUsername);
}