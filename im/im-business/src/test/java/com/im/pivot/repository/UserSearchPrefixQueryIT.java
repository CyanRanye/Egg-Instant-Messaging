package com.im.pivot.repository;

import com.im.pivot.entity.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * P2 搜索优化：确认真实 MySQL 上 `searchUsersByPrefix` 的 JPQL（含 countQuery）可执行。
 *
 * <p>默认跳过，手动运行：
 * <pre>
 * P1_DB_IT=true mvn -pl im-business -am -Dtest=UserSearchPrefixQueryIT \
 *   -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 只做 SELECT，不写库、不改表结构。</p>
 */
@EnabledIfEnvironmentVariable(named = "P1_DB_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserSearchPrefixQueryIT {

    @Autowired
    private UserRepository userRepository;

    @Test
    void prefixQueryExecutesOnRealMySql() {
        Page<User> page = userRepository.searchUsersByPrefix(
                "definitely-no-such-prefix",
                PageRequest.of(0, 5, Sort.by(Sort.Direction.ASC, "username")));

        assertNotNull(page);
        assertFalse(page.hasContent(), "虚构前缀不应命中任何用户");
    }
}
