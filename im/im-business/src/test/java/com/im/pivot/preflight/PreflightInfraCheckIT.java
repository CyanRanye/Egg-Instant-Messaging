package com.im.pivot.preflight;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.Properties;

/**
 * 压测前置体检（只读）：打印数据库与 Redis 的关键容量/持久化参数。
 *
 * <p>手动运行：
 * <pre>
 * PREFLIGHT=true mvn -pl im-business -am -Dtest=PreflightInfraCheckIT \
 *   -Dsurefire.failIfNoSpecifiedTests=false test
 * </pre>
 * 只执行 SELECT / INFO，不改任何数据或结构。</p>
 */
@EnabledIfEnvironmentVariable(named = "PREFLIGHT", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PreflightInfraCheckIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Test
    void printDatabaseAndRedisHeadroom() {
        System.out.println("[PREFLIGHT] db.version="
                + jdbcTemplate.queryForObject("SELECT VERSION()", String.class));
        System.out.println("[PREFLIGHT] db.max_connections="
                + jdbcTemplate.queryForObject("SELECT @@max_connections", Integer.class));
        System.out.println("[PREFLIGHT] db.event_scheduler="
                + jdbcTemplate.queryForObject("SELECT @@event_scheduler", String.class));
        System.out.println("[PREFLIGHT] db.innodb_flush_log_at_trx_commit="
                + jdbcTemplate.queryForObject("SELECT @@innodb_flush_log_at_trx_commit", Integer.class));
        System.out.println("[PREFLIGHT] db.sync_binlog="
                + jdbcTemplate.queryForObject("SELECT @@sync_binlog", Integer.class));
        System.out.println("[PREFLIGHT] db.partitions=" + jdbcTemplate.queryForList(
                "SELECT PARTITION_NAME, PARTITION_DESCRIPTION FROM information_schema.PARTITIONS "
                        + "WHERE table_schema = DATABASE() AND table_name = 'private_messages' "
                        + "ORDER BY PARTITION_ORDINAL_POSITION"));
        System.out.println("[PREFLIGHT] db.approx_rows=" + jdbcTemplate.queryForList(
                "SELECT table_name, table_rows FROM information_schema.TABLES "
                        + "WHERE table_schema = DATABASE() "
                        + "AND table_name IN ('private_messages','chatql','conversation_unread')"));

        try {
            Properties info = redisTemplate.execute((RedisCallback<Properties>) connection ->
                    connection.serverCommands().info());
            if (info != null) {
                System.out.println("[PREFLIGHT] redis.version=" + info.getProperty("redis_version")
                        + " maxmemory=" + info.getProperty("maxmemory")
                        + " policy=" + info.getProperty("maxmemory-policy")
                        + " appendonly=" + info.getProperty("appendonly")
                        + " rdb_last_bgsave_status=" + info.getProperty("rdb_last_bgsave_status")
                        + " connected_clients=" + info.getProperty("connected_clients"));
            }
        } catch (Exception e) {
            System.out.println("[PREFLIGHT] redis.info=unavailable: " + e.getMessage());
        }
    }
}
