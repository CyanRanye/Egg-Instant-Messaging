package com.im.pivot.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P2-1 新增查询的真实执行验证：确认 `findFriendUsernamesIn` 能被执行（不写库）。
 *
 * <p>默认跳过，手动运行：
 * <pre>
 * P1_DB_IT=true mvn -pl im-business -am -Dtest=UserContactRepositoryQueryIT \
 *   -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 使用应用自身 datasource（Nacos 的 im 配置），只做 SELECT。</p>
 */
@EnabledIfEnvironmentVariable(named = "P1_DB_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserContactRepositoryQueryIT {

    @Autowired
    private UserContactRepository userContactRepository;

    @Test
    void friendCandidatesQueryExecutes() {
        List<String> friends = userContactRepository.findFriendUsernamesIn(
                "definitely-not-a-real-user", List.of("a", "b", "c"));

        assertNotNull(friends);
        assertTrue(friends.isEmpty(), "虚构用户不应命中任何好友");
    }
}
