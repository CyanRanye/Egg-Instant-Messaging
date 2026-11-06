package com.im.pivot.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1-1 投影查询的真实执行验证：确认 `findAllUsernames` 能被 Spring Data 正常创建并执行。
 *
 * <p>默认跳过，手动运行：
 * <pre>
 * P1_DB_IT=true mvn -pl im-business -am -Dtest=UserRepositoryProjectionIT \
 *   -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 使用应用自身的 datasource（Nacos 的 im 配置），只做 SELECT，不写库。</p>
 */
@EnabledIfEnvironmentVariable(named = "P1_DB_IT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class UserRepositoryProjectionIT {

    @Autowired
    private UserRepository userRepository;

    @Test
    void projectionQueryExecutesAndReturnsOnlyUsernames() {
        Page<String> page = userRepository.findAllUsernames(
                PageRequest.of(0, 3, Sort.by(Sort.Direction.ASC, "id")));

        assertNotNull(page);
        assertTrue(page.getContent().size() <= 3, "分页大小必须生效");
        page.getContent().forEach(username -> assertNotNull(username, "投影结果不能包含 null 用户名"));
        assertEquals(page.getTotalElements() >= page.getContent().size(), true,
                "总数应不小于当前页条数");
    }
}
