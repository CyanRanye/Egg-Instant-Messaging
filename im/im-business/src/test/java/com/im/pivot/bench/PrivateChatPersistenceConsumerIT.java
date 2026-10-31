package com.im.pivot.bench;

import com.alibaba.cloud.nacos.NacosConfigAutoConfiguration;
import com.alibaba.cloud.nacos.NacosServiceAutoConfiguration;
import com.alibaba.cloud.nacos.discovery.NacosDiscoveryAutoConfiguration;
import com.alibaba.cloud.nacos.registry.NacosServiceRegistryAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.im.pivot.config.NodeIdentity;
import com.im.pivot.config.RocketMQConfig;
import com.im.pivot.handler.PrivateChatPersistenceConsumer;
import com.im.pivot.model.PrivateChatMqMessage;
import com.im.pivot.repository.PrivateMessageRepository;
import com.im.pivot.service.PendingRecallService;
import com.im.pivot.service.PrivateChatDeliveryPublisher;
import com.im.pivot.service.PrivateChatPersistenceService;
import com.im.pivot.service.UnreadCountService;
import com.im.pivot.service.UserNodeRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.autoconfigure.DataJpaRepositoriesAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Phase 2 端到端冒烟：RocketMQ 持久化 Topic -> 批量落库 -> Redis 未读 -> 节点投递（接收方离线时跳过）。
 *
 * 手动运行：
 *   PHASE2_IT=true BENCH_DB_PASSWORD=<root密码> mvn -pl im-business -am \
 *     -Dtest=PrivateChatPersistenceConsumerIT test
 *
 * 需要本地 RocketMQ(9876)、Redis(6379)、MySQL 的 im_bench.private_messages（Phase 2 新结构）。
 */
@EnabledIfEnvironmentVariable(named = "PHASE2_IT", matches = "true")
@SpringBootTest(
        classes = PrivateChatPersistenceConsumerIT.App.class,
        properties = {
                "spring.config.name=phase2-private-chat-it",
                "spring.cloud.nacos.config.enabled=false",
                "spring.cloud.nacos.config.import-check.enabled=false",
                "spring.cloud.nacos.discovery.enabled=false",
                "spring.cloud.discovery.enabled=false",
                "spring.cloud.service-registry.auto-registration.enabled=false",
                "spring.main.web-application-type=none",
                "spring.main.banner-mode=off",
                "spring.jpa.hibernate.ddl-auto=none",
                "spring.jpa.open-in-view=false",
                "spring.jpa.show-sql=false",
                "spring.datasource.hikari.maximum-pool-size=16",
                "spring.data.redis.host=127.0.0.1",
                "spring.data.redis.port=6379",
                "spring.data.redis.password=",
                "rocketmq.name-server=127.0.0.1:9876",
                "rocketmq.producer.group=phase2-it-producer",
                "rocketmq.producer.send-message-timeout=5000",
                "logging.level.root=WARN"
        }
)
class PrivateChatPersistenceConsumerIT {

    private static final String DEFAULT_URL = "jdbc:mysql://127.0.0.1:3306/im_bench"
            + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8";

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        ensureBenchSchema();
        registry.add("spring.datasource.url",
                () -> System.getenv().getOrDefault("BENCH_DB_URL", DEFAULT_URL));
        registry.add("spring.datasource.username",
                () -> System.getenv().getOrDefault("BENCH_DB_USER", "root"));
        registry.add("spring.datasource.password",
                () -> System.getenv().getOrDefault("BENCH_DB_PASSWORD", ""));
    }

    private static void ensureBenchSchema() {
        String user = System.getenv().getOrDefault("BENCH_DB_USER", "root");
        String password = System.getenv().getOrDefault("BENCH_DB_PASSWORD", "");
        String base = "jdbc:mysql://127.0.0.1:3306/?useSSL=false&allowPublicKeyRetrieval=true"
                + "&serverTimezone=UTC&characterEncoding=UTF-8";
        try (Connection conn = DriverManager.getConnection(base, user, password);
             Statement st = conn.createStatement()) {
            st.execute("CREATE DATABASE IF NOT EXISTS im_bench CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
            st.execute("DROP TABLE IF EXISTS im_bench.private_messages");
            st.execute("CREATE TABLE im_bench.private_messages (id bigint(20) NOT NULL,"
                    + "sender_id bigint(20) NOT NULL, receiver_id bigint(20) NOT NULL,"
                    + "content text CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci NOT NULL,"
                    + "sent_time datetime NOT NULL,"
                    + "tp varchar(255) DEFAULT NULL, client_id varchar(64) DEFAULT NULL,"
                    + "PRIMARY KEY (id) USING BTREE,"
                    + "UNIQUE KEY uk_private_sender_client (sender_id, client_id) USING BTREE,"
                    + "KEY idx_sender_receiver_sent (sender_id,receiver_id,sent_time) USING BTREE,"
                    + "KEY idx_receiver_sender_sent (receiver_id,sender_id,sent_time) USING BTREE"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci ROW_FORMAT=DYNAMIC");
            st.execute("DROP TABLE IF EXISTS im_bench.conversation_unread");
            st.execute("CREATE TABLE im_bench.conversation_unread ("
                    + "receiver_id bigint(20) NOT NULL, sender_id bigint(20) NOT NULL,"
                    + "unread_count int(11) NOT NULL DEFAULT 0,"
                    + "PRIMARY KEY (receiver_id,sender_id) USING BTREE"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci");
            st.execute("DROP TABLE IF EXISTS im_bench.user_contacts");
            st.execute("DROP TABLE IF EXISTS im_bench.users");
            st.execute("CREATE TABLE im_bench.users (id bigint NOT NULL AUTO_INCREMENT, username varchar(50) NOT NULL,"
                    + "PRIMARY KEY(id), UNIQUE KEY uk_users_username(username)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.execute("INSERT INTO im_bench.users(username) VALUES ('bench-a'),('bench-b')");
            st.execute("CREATE TABLE im_bench.user_contacts (id bigint NOT NULL AUTO_INCREMENT,"
                    + "username varchar(50) NOT NULL, contact_username varchar(50) NOT NULL,"
                    + "PRIMARY KEY(id), UNIQUE KEY uk_contact(username,contact_username)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
            st.execute("INSERT INTO im_bench.user_contacts(username,contact_username) VALUES ('bench-a','bench-b')");
        } catch (Exception e) {
            throw new IllegalStateException("准备 im_bench 失败: " + e.getMessage(), e);
        }
    }

    @Autowired
    private PrivateChatPersistenceConsumer consumer;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void persistsViaRocketMqAndUpdatesUnreadCount() throws Exception {
        long messageId = System.currentTimeMillis() * 1_000_000L + 7;
        long senderId = 9001;
        long receiverId = 9002;
        String clientId = UUID.randomUUID().toString();

        jdbcTemplate.execute("TRUNCATE TABLE private_messages");
        redisTemplate.delete(List.of("im:unread:total:" + receiverId,
                "im:unread:conv:" + receiverId + ":" + senderId));

        long readyDeadline = System.currentTimeMillis() + 20_000;
        while (!consumer.isReady() && System.currentTimeMillis() < readyDeadline) {
            Thread.sleep(200);
        }
        assertTrue(consumer.isReady(), "私聊持久化消费者未在 20s 内就绪");

        PrivateChatMqMessage message = new PrivateChatMqMessage(
                messageId,
                clientId,
                senderId,
                receiverId,
                "bench-sender",
                "bench-sender",
                "bench-receiver",
                "phase2-it-message",
                null,
                LocalDateTime.now().toString(),
                System.currentTimeMillis(),
                null,
                1,
                null
        );
        String body = objectMapper.writeValueAsString(message);

        org.apache.rocketmq.client.producer.DefaultMQProducer producer =
                new org.apache.rocketmq.client.producer.DefaultMQProducer("phase2-it-direct-producer");
        producer.setNamesrvAddr("127.0.0.1:9876");
        producer.start();
        try {
            org.apache.rocketmq.common.message.Message mqMessage =
                    new org.apache.rocketmq.common.message.Message(
                            RocketMQConfig.PRIVATE_CHAT_PERSIST_TOPIC,
                            body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            producer.send(mqMessage);
            // 同一消息重发一次，验证 INSERT IGNORE 幂等
            producer.send(mqMessage);
        } finally {
            producer.shutdown();
        }

        long deadline = System.currentTimeMillis() + 20_000;
        Integer rows = 0;
        while (System.currentTimeMillis() < deadline) {
            rows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM private_messages WHERE id = ?", Integer.class, messageId);
            if (rows != null && rows == 1) {
                break;
            }
            Thread.sleep(200);
        }

        assertEquals(1, rows, "消息应通过 MQ 异步落库");
        Long unread = null;
        while (System.currentTimeMillis() < deadline) {
            String value = redisTemplate.opsForValue().get("im:unread:total:" + receiverId);
            if (value != null) {
                unread = Long.parseLong(value);
                break;
            }
            Thread.sleep(200);
        }
        assertTrue(unread != null, "未读计数应有值");
        assertEquals(1L, unread.longValue(), "重复消息不能重复增加未读");

        redisTemplate.delete(List.of("im:unread:total:" + receiverId,
                "im:unread:conv:" + receiverId + ":" + senderId));
        jdbcTemplate.execute("TRUNCATE TABLE private_messages");
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration(exclude = {
            DataJpaRepositoriesAutoConfiguration.class,
            DataRedisReactiveAutoConfiguration.class,
            DataRedisRepositoriesAutoConfiguration.class,
            NacosConfigAutoConfiguration.class,
            NacosDiscoveryAutoConfiguration.class,
            NacosServiceRegistryAutoConfiguration.class,
            NacosServiceAutoConfiguration.class
    })
    @EnableJpaRepositories(basePackageClasses = PrivateMessageRepository.class)
    @EntityScan("com.im.pivot.entity")
    @Import({
            PrivateChatPersistenceConsumer.class,
            PrivateChatPersistenceService.class,
            UnreadCountService.class,
            PendingRecallService.class,
            PrivateChatDeliveryPublisher.class,
            UserNodeRegistry.class,
            NodeIdentity.class
    })
    static class App {
        @Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }
    }
}
